# Liblib 文生图 App

将 [liblib.art](https://www.liblib.art) 在线 WebUI 的**文生图**功能复刻到 Android 手机上，解决网页在手机上不好用的痛点：

1. **6 个 LoRA 全部平铺展示** —— 每个 LoRA 独立一行，带名称、权重滑条、删除按钮，不再折叠隐藏
2. **参数不丢** —— 提示词、底模、LoRA、步数等全部本地持久化，切后台/进程被杀后回来自动恢复
3. **大触控目标** —— 按钮 ≥52dp、区块间距 16dp、滑条独立成行，减少误触
4. **图库历史参数加载** —— 浏览历史生成图片，一键把该图的完整参数（含 6 个 LoRA 权重）带回表单
5. **任务进度与取消** —— 3 秒轮询进度，可随时取消；app 重启自动恢复对进行中任务的跟踪
6. **详细日志 + 导出** —— 全部网络请求/响应、登录、任务状态落盘，支持一键导出分享排查
7. **图库多选打包下载** —— 勾选多张图，预览大图（OSS 缩放）打包为 zip，直接存入系统「下载」目录（Android 10+ 走 MediaStore，低版本回退系统分享）
8. **高清修复（HiResFix）** —— 开关开启后自动生成 hiResFixInfo，重绘幅度/步数/放大倍率可编辑并持久化

## 功能清单（对照 PLAN.md）

| PLAN 目标 | 状态 |
|---|---|
| (1) WebView 弹窗短信登录，返回 Cookie | ✅ |
| (2) 分析 /sd 页面 API 复刻文生图界面 | ✅ |
| (3) 自动带入上次绘图参数 | ✅（本地持久化 + 服务端 geniusPayload 兜底） |
| (4) 生成任务取消 | ✅ |
| (5) 只实现文生图基础功能 | ✅ |
| (6) 图库的历史参数加载 | ✅ |

## 构建

要求：JDK 17+（本机用 21）、Android SDK（compileSdk 34）、Gradle 8.5（wrapper 自带）。

```powershell
# 构建 debug APK
.\gradlew.bat :app:assembleDebug

# 输出
# app\build\outputs\apk\debug\app-debug.apk

# 安装到已连接设备
D:\Android\sdk\platform-tools\adb.exe install -r app\build\outputs\apk\debug\app-debug.apk
```

国内镜像已在 [settings.gradle.kts](settings.gradle.kts) 配置（阿里云），依赖可直接拉取。

## 使用

1. 启动 app → 右上角「登录」→ WebView 打开 liblib.art 完成短信登录（成功后自动返回，Cookie 已捕获）
2. 主界面填写提示词、选择底模、添加 LoRA（搜索添加，全部平铺展示）
3. 点「生成图片」→ 进度卡片实时显示，可取消
4. 顶栏🖼 图库图标 → 点历史图片 →「加载该图历史参数」→ 回主界面直接改直接生成
5. 顶栏 ☰ 日志图标 → 查看运行日志 →「导出」走系统分享面板发出 txt
6. 图库右上角「多选下载」勾选多张图片 →「打包下载」生成 zip → 直接存入系统「下载」目录；也可点右上角删除图标删除单张图（经 `/gateway/sd-api/generate/image/delete`）
7. 主界面「高清修复 HiResFix」开关打开后，重绘幅度/步数/放大倍率生效并随参数持久化

## 代码结构

```
app/src/main/java/com/liblib/webui/
├── MainActivity.kt          # 单 Activity，状态式导航 (Main/Login/Logs/Gallery)
├── data/
│   ├── ApiClient.kt         # OkHttp 封装：域名、token/webid/Cookie 头、timestamp、统一日志
│   ├── LiblibApi.kt         # 全部业务接口 + 文生图 payload 构造
│   ├── Models.kt            # ModelItem / LoraItem / GenerateParams / TaskInfo / GalleryItem
│   ├── ParamsStore.kt       # 上次绘图参数持久化 + geniusPayload/taskParam 解析
│   ├── SessionStore.kt      # 登录会话（EncryptedSharedPreferences 加密存储）
│   ├── AppServices.kt       # 全局服务入口
│   └── ModelCoverCache.kt   # LoRA 缩略图 cover 缓存（10 天有效期，避免每次恒搜索 API）
├── vm/GenerateViewModel.kt  # 主界面状态、提交、3s 轮询、取消、图库
├── ui/
│   ├── GenerateScreen.kt    # 主界面（提示词/LoRA/参数/进度/结果）
│   ├── LoginScreen.kt       # WebView 登录 + Cookie 捕获
│   ├── GalleryScreen.kt     # 图库 + 历史参数加载（点选、多选、删除、打包下载、前后切换）
│   └── LogScreen.kt         # 日志查看 + 导出
└── log/LogStore.kt          # 内存环形缓冲 + 落盘 + 导出
```

补充说明：
- **LoRA 权重** 支持滑条与手动输入框双向同步（0~1.5，滑杆拖动同时更新输入框，输入框合法值时同步滑条）
- **LoRA cover** 缺失时先查 ModelCoverCache（10 天有效期），再按模型名搜索 API 补全并写回缓存
- **图片加载** 统一走 Coil，带浏览器 UA/Referer；失败时写日志并回退下一级候选 URL（原图 → 水印图，预览走 ossPreview 缩放参数）

## API 接口文档

站点接口的完整分析（域名、请求头、各端点、payload 结构、字段含义、已知风险点）见 **[AGENTS.md](AGENTS.md)** 的「API 参考」章节——后续开发改动接口相关代码前必读。
