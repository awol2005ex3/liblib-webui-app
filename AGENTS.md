
# AGENTS.md — 开发规范与 API 参考

本文件是后续开发（人类或 AI Agent）的规范文档。**改动接口相关代码前，必读「API 参考」章节。**

---

## 1. 技术栈与架构约定

- **语言/框架**：Kotlin 1.9.22 + Jetpack Compose（Material3），AGP 8.2.2，compileSdk 34，minSdk 26
- **架构**：轻量 MVVM —— 单 Activity + `GenerateViewModel`（StateFlow）+ 数据层对象；**不引入 Hilt/Ktor/Retrofit**，网络用 OkHttp 直连，JSON 用 `org.json`
- **导航**：状态式导航（`enum class Screen`），不引入 Navigation-Compose
- **依赖注入**：全局服务走 `AppServices` 单例（`session` / `params` / `coverCache`（LoRA cover 缓存）/ `imageLoader`），不要新建 DI 框架
- **图片加载**：统一走 Coil，通过 `AppServices.imageRequest()` 构造（带浏览器 UA + Referer + 失败日志 Listener）；不要裸 URL 直连 liblib CDN（易被防盗链拦截）
- **预览图**：所有图片必须走 `ossPreview()` 拼 OSS 缩放参数（白名单域名 `.liblib.cloud`/`.liblib.art` 才生效，GIF 不转 webp），不要加载全尺寸原图 PNG
- **并发**：ViewModel 内 `viewModelScope`；所有网络调用必须 `withContext(Dispatchers.IO)` 包裹（main-safe），IO 细节收敛在 data 层
- **注释与日志文案**：一律中文

## 2. 强制规范

1. **所有网络请求必须写日志**：URL、请求 body（截断 1500 字）、HTTP 状态、响应 body（截断 3000 字）、业务错误码 —— 用户依赖日志导出排障，不允许"静默"请求
2. **Token 只存加密存储**：登录态存 `SessionStore`（EncryptedSharedPreferences），禁止明文 SharedPreferences / 日志明文打印 token（用 `SessionStore.redact()`）
3. **参数必须持久化**：任何影响生成的表单变更调用 `vm.persistParams()`，这是"刷新不丢参数"的核心需求，不允许遗漏
4. **不要在高频路径打日志**：输入框 onValueChange 链路上的 `ParamsStore.save()` 不打日志（会刷屏）；只在提交、加载、登录等事件点打 INFO
5. **UI 触控规范**：主按钮 ≥52dp 高，区块间距 ≥16dp，可点条目 ≥48dp（针对手机误触痛点，不允许做成紧凑 PC 布局）
6. **LoRA 必须全部平铺展示**：不允许折叠/横向滚动隐藏（这是本 app 存在的首要理由）
7. **LoRA cover 必须补全**：从 `taskParam` 恢复的 LoRA 无 cover 字段时，先查 ModelCoverCache（10 天 TTL），再按模型名搜索 API 补全；禁止 UI 渲染空缩略图
8. **改动 payload 结构时**：对照下方 API 参考的字段表，并在真机验证一次提交（用户负责实机测试）
9. **编译验证**：改完必须跑 `.\gradlew.bat :app:assembleDebug` 通过才算完成

## 3. 构建与测试

```powershell
.\gradlew.bat :app:assembleDebug          # 构建
# APK: app\build\outputs\apk\debug\app-debug.apk
D:\Android\sdk\platform-tools\adb.exe devices   # 查设备
D:\Android\sdk\platform-tools\adb.exe install -r app\build\outputs\apk\debug\app-debug.apk
```

无单元测试；验证方式为真机操作 + 日志页排查。日志导出：日志页右上角「导出」→ 系统分享面板 → txt（合并所有会话日志文件，位于 `files/logs/`）。

---

## 4. API 参考（liblib.art 逆向分析，2026-12 实测有效）

> 分析来源：`https://www.liblib.art/sd` 页面 JS bundle（`_app`、`sd`、`5998`、`3122` 等 chunk）+ 浏览器登录态实际请求验证。
> 代码落地位置：[ApiClient.kt](app/src/main/java/com/liblib/webui/data/ApiClient.kt)、[LiblibApi.kt](app/src/main/java/com/liblib/webui/data/LiblibApi.kt)、[GalleryDownloader.kt](app/src/main/java/com/liblib/webui/data/GalleryDownloader.kt)、[ModelCoverCache.kt](app/src/main/java/com/liblib/webui/data/ModelCoverCache.kt)

### 4.0 全端点总清单（分析过程中出现过的全部 API，勿重复摸索）

**状态说明**：`已接入`=app 代码在用；`已实测`=浏览器登录态真实调通拿到响应；`仅逆向`=只从 JS 源码提取，未调用；`参数未确认`=调用过但入参没试对。

| 端点 | 状态 | 说明 |
|---|---|---|
| `/gateway/sd-api/model/search` | 已接入·已实测 | 模型搜索，见 4.3 |
| `/gateway/sd-api/generate/image` | 已接入·仅逆向 | 提交生图，见 4.4；响应结构未实测（4.6 风险1） |
| `/gateway/sd-api/generate/progress/msg/v3` | 已接入·已实测 | 任务列表，见 4.3/4.5 |
| `/gateway/sd-api/generate/progress/msg/v3/{generateId}` | 已接入·仅逆向 | 单任务进度（页面轮询逻辑已逆向：`{flag:0}`，3s 间隔，images 非空=完成） |
| `/gateway/sd-api/generate/stop-anyway` | 已接入·仅逆向 | 取消任务 `{generateId}`，响应结构未知 |
| `/gateway/sd-api/generate/image/history` | 已接入·已实测 | 图库，见 4.3/4.7 |
| `/gateway/sd-api/gen/tool/gen/history` | 已实测·勿用 | `{pageNo,pageSize}` 返回 `{list:[],total:0}` 恒空 |
| `/gateway/sd-api/gen/tool/result/img/param` | 已实测·参数未确认 | 取单图参数；`{imageId:1112775030}`、`{outputId}`、`{id}`、`{imageId:"字符串"}` 均 `400 错误码2000005`。参数加载已改用图库 `taskParam`，此端点放弃 |
| `/gateway/sd-api/generate/sd3/image/history` | 已实测·未接入 | V3 快捷生图历史，结构：`{list:[{id,userId,generateId,modelKey,legal,imageId,width,height,createTime,...}],total,hasMore}`，与本 app 流程无关 |
| `/gateway/sd-api/generate/image/testing` | 仅逆向 | 模板试生成 `rawOpusTemplate` |
| `/gateway/sd-api/generate/comfy/check/param` | 仅逆向 | Comfy 参数校验（`cD`，入参 r） |
| `/gateway/sd-api/generate/accelerate` | 仅逆向 | 生成加速（VIP，`X` 入参 n） |
| `/gateway/sd-api/generate/web/ui/img/face/enhance/...` | 仅逆向 | 人脸修复相关 |
| `/gateway/sd-api/generate/sd3/workFlow/use`、`.../use/history` | 仅逆向 | 快捷生图工作流 |
| `/gateway/sd-api/generate/feedback/submit` | 仅逆向 | 生成结果反馈 |
| `/gateway/sd-api/generate/sd-template-task/{startTask,abort,task-list,task-detail,favorite,collect/task-list,feedback,favoriteDetail}` | 仅逆向 | 模板任务体系（startTask=Vt, abort=Pt），未接入 |
| `/gateway/sd-api/generate/image/delete` | 已接入·已实测 | **删图库图片**：`{"idList":["<GalleryItem.id>"]}` → `{code:0,data:true}`（chrome-devtools 实测，2026-12-09） |
| `/gateway/sd-api/gen/tool/gen/img/del` | 仅逆向·勿用 | 删历史图（端点映射 li），图库页实际不用它；传 `outputId` 不生效 |
| `/gateway/sd-api/gen/tool/img/model/recommend` | 仅逆向 | 模型推荐（cO） |
| `/api/www/model/search` | 已实测·参数未确认 | 社区模型搜索；`{page,pageSize}` 与 `{page,pageSize,type:"lora"}` 均 `500 请求模型查询失败`，需站点内部参数，勿用（用上面的 sd-api/model/search） |
| `/api/www/img/group/search` | 仅逆向 | 首页图片分组 |
| `/api/www/img/generate` | 仅逆向 | 首页生成入口 |
| `/api/www/img/watermark/check` | 仅逆向 | 水印检查 |
| `/api/www/member/account?isApp=false` | 已接入·已实测 | **GET**（本 app 唯一 GET 接口）：剩余可用积分/算力，见 4.8；响应 `data.attr.usablePower` = 页面「可用算力」，`data.accountLevelName`=会员等级；调用封装 `LiblibApi.accountInfo()` + `ApiClient.getJson()` |
| `/api/www/account/list`、`/api/www/member/packages?packageType=TRAIN\|TEAM`、`/api/www/user-group/bestGroup`、`/api/www/banner/community/getBanner`、`/api/www/landing-activities/getById?id=N`、`/api/www/community/myMsg\|msgCounter`、`/api/www/public/tag/search`、`/api/www/log/acceptor/f`、`/api/www/client/event/report` | 仅逆向·未接入 | 站点通用（账号/套餐/横幅/消息/埋点），页面加载时自动调用，本 app 不需要 |
| `https://bridge.liblib.art/gateway/sd-api/generate/progress/msg/v3?timestamp=...`（fetch） | 已实测 | 即任务列表端点在页面上的实际调用形态（带 timestamp query） |
| `/api/www/img/getDownloadUrl` | 仅逆向·勿用 | 站点单图下载：body `{fileUrl,mediaType:1,needAiWaterMark:bool,detailUuid}`，轮询 10 次拿 `downloadUrl`；无水印高清图走会员校验（见 4.10），本项目多图下载不用它 |

**端点发现方法（下次分析新接口用，不用再逆向一遍）**：页面 JS 里有一张明文端点映射表（`_app` chunk 内，形如 `iP:"/gateway/sd-api/gen/tool/gen/history"`）。因为 chunk 文件名 hash 会随发版变化，先在页面执行 `Array.from(document.scripts).map(s=>s.src)` 拿到最新 chunk 列表，再 fetch 后用正则 `[\"'`](.*?(?:sd-api|generate\\/)[^\"'`]*)[\"'`]` 扫字符串；或直接用 4.9 的探测法实测。

### 4.1 域名与请求约定

| 项 | 值 |
|---|---|
| 网关域名（`/gateway/**`） | `https://bridge.liblib.art` |
| 业务域名（`/api/**`） | `https://api2.liblib.art` |
| 图片 CDN | `https://liblibai-online.liblib.cloud`、`https://liblibai-tmp-image.liblib.cloud`（storagePath 拼前缀）、`https://images-wm.liblib.cloud`（带水印） |
| 方法 | 全部 POST，`Content-Type: application/json` |
| 必带请求头 | `token: <usertoken cookie 值>`、`webid: <webid>`、`Cookie: <全部 .liblib.art cookie>` |
| query | 每个请求追加 `timestamp=<毫秒>`（站点 axios 拦截器行为，服务端可能校验） |
| 可选头 | `Origin/Referer: https://www.liblib.art`（本项目已带） |

**响应包络**：`{"code":0,"msg":"","data":...}` —— `code==0` 成功；`401` 或 `1100000101`（msg「非法请求，Token不存在」）= 登录失效；`500` + 业务 msg = 业务错误（如模型搜索缺参数「系统异常 2000004」）。

### 4.2 登录（WebView 捕获）

- 打开 `https://www.liblib.art`，用户完成短信登录
- 检测成功：`CookieManager.getCookie()` 对 www / bridge / api2 三个域名合并后含 `usertoken` 或 `liblibai_usertoken`
- `token` 头 = 该 cookie 值；`webid` 从 cookie 取（站点 `(0,f.ey)()`，来源未完全确认，**缺省时不带头实测可通**）
- 登录页用桌面 UA（避免跳移动版站点）

### 4.3 端点清单

| 功能 | 端点 | 请求 body | 响应 data |
|---|---|---|---|
| 模型搜索（底模/LoRA/VAE） | `/gateway/sd-api/model/search` | `{"keyword":"","modelTypeId":1\|5\|11,"subscribeType":1}`（1=Checkpoint，5=LORA，11=VAE；`subscribeType:1`=已订阅/我的） | `ModelItem[]`：`modelId, modelVersionId, modelName, modelVersionName, cover, baseType, triggerWord, suffix, defaultModel` |
| **剩余可用积分（算力）** | `GET /api/www/member/account?isApp=false` | 无 body（唯一 GET 接口） | `{accountLevelName, attr:{usablePower,totalPower,usedPower,freeUsablePower,rechargeUsablePower}}`，见 4.8 |
| **提交生图** | `/gateway/sd-api/generate/image` | 见 4.4 | 未知（见 4.6 风险） |
| 任务列表 | `/gateway/sd-api/generate/progress/msg/v3` | `{"pageNo":1,"pageSize":10,"bizType":"SD"}` | `TaskInfo[]`（最近任务，含已完成出图的） |
| 单任务进度 | `/gateway/sd-api/generate/progress/msg/v3/{generateId}` | `{"flag":0}` | 单个 TaskInfo 对象 |
| **取消任务** | `/gateway/sd-api/generate/stop-anyway` | `{"generateId":"859225147"}` | — |
| **图库（历史）** | `/gateway/sd-api/generate/image/history` | `{"pageNo":1,"pageSize":18}` | `{"list":[GalleryItem],"total","pageNo","pageSize","offset","hasMore"}` |
| **删除图库图片** | `/gateway/sd-api/generate/image/delete` | `{"idList":["<GalleryItem.id>"]}`（**id 字段，不是 outputId**；可传多个 id 批量删） | `true`（包在 `{code,msg,data}` 中） |
| 生成图片参数（备用） | `/gateway/sd-api/gen/tool/result/img/param` | 参数名未确认（imageId/outputId/id 均 400），**暂不使用** | — |
| 另一历史（空） | `/gateway/sd-api/gen/tool/gen/history` | `{"pageNo":1,"pageSize":N}` | `{list:[],total}` 实测为空，勿用 |
| V3 快捷生图历史 | `/gateway/sd-api/generate/sd3/image/history` | `{"pageNo":1,"pageSize":N}` | 另一套结构（modelKey 等），非本 app 所用流程 |

其他已知端点（未接入）：`/gateway/sd-api/generate/image/testing`（模板测试）、`/gateway/sd-api/generate/comfy/check/param`、`/gateway/sd-api/generate/accelerate`（VIP加速）、`/gateway/sd-api/generate/sd3/workFlow/used/history`、`/gateway/sd-api/sd-template-task/*`（模板任务 startTask/abort/task-list）、`/api/www/model/search`（社区模型搜索，参数不同）。

### 4.4 提交生图 payload（核心）

结构复刻自页面真实任务的 `frontCustomerReq.geniusPayload`（服务端已接受过的完整请求体），`generateType: 21` = 文生图：

```jsonc
{
  "checkpointId": 21501635,          // 底模 modelVersionId（不是 modelId！）
  "promptMagic": 0,                  // 0=关闭 1=开启 -1=特殊模型
  "generateType": 21,                // 21=文生图（subTypeName「文生图」）
  "frontCustomerReq": {
    "frontId": "<UUID>",             // 每次生成新 UUID
    "windowId": "",
    "tabType": "txt2img",
    "conAndSegAndGen": "gen"
  },
  "originalPrompt": "完整提示词",
  "triggerWords": "lora触发词1,lora触发词2",   // 各 LoRA 触发词逗号拼接，可为空串
  "text2img": {
    "prompt": "...",
    "negativePrompt": "...",
    "extraNetwork": "",
    "samplingMethod": 1,             // 固定 1 = Euler
    "samplingStep": 50,              // 步数（站点默认 30）
    "width": 1024, "height": 1024,
    "imgCount": 1,                   // 张数
    "cfgScale": 10,                  // 站点默认 3.5
    "seed": -1,                      // -1 = 随机
    "seedExtra": 0, "clipSkip": 2, "randnSource": 0,
    "hiresSteps": 30, "denoisingStrength": 0.75,
    "restoreFaces": 0, "hiResFix": 0, "tiling": 0,
    "quality": "1",
    "original_prompt": "...",         // 站点会带上，保持一致
    "hiResFixInfo": {                 // hiResFix=1 时必带
      "upscaler": 16,                 // 放大模型 id，枚举来自 /common/enums（UpscalerHiresEnum）
      "upscaleBy": 2,                 // 放大倍率
      "resizeWidth": 2048, "resizeHeight": 2048   // = width/height × upscaleBy
    }
  },
  "additionalNetwork": [             // LoRA 列表，顺序即叠加顺序
    {
      "modelId": 23553676,           // 注意：值是 modelVersionId！
      "type": 0,
      "weight": 0.7,
      "modelName": "特蕾西娅",
      "modelVersionName": "魔塔flux",
      "triggerWord": "mingrifangzhouteleixiya",
      "url": "https://...封面图...",
      "selectedTriggerWords": ["mingrifangzhouteleixiya"],  // 触发词为空则 []
      "trigger_word": "..."
    }
  ],
  "taskQueuePriority": 1
}
```

**站点默认常量**（逆向自 `_app` chunk）：`SAMPLING_METHOD:1, SAMPLING_STEP:30, CFG_SCALE:3.5, SEED:-1, RESTORE_FACES:0, TILING:0, HI_RES_FIX:0, DENOISING_STRENGTH:0.75, PROMPT_MAGIC:1, NONE_MAGIC:0, SOURCE:0, BIZ_TYPE:22, USE_LCM:false`。

**提交 payload 的组装约定**（`LiblibApi.buildTxt2ImgPayload`）：
- 以 `GenerateParams.text2imgExtras`（上次任务 text2img 全量 JSON 的克隆）为底，UI 控制字段覆盖写入
  —— clipSkip/samplingMethod/quality/hiResFixInfo.upscaler 等不丢；
- `hiResFix/hiresSteps/denoisingStrength/upscaleBy` 是显式参数（UI 可编辑），提交时写入 text2img 与 hiResFixInfo；
- `hiResFix` 用 0/1 数字，`quality` 用字符串 `"1"`，与页面一致；
- 历史参数还原：图库 `taskParam.text2img` → `ParamsStore.fromGeniusPayload()`，全量存入 text2imgExtras。

### 4.5 TaskInfo（列表/进度响应）字段

| 字段 | 含义 |
|---|---|
| `generateId` | 任务 ID（字符串），进度/取消都用它 |
| `subStatus` | **<2 = 进行中**，2 = 结束 |
| `percentCompleted` | 0-100 进度 |
| `currentSteps` / `totalStep` | 当前步数（totalStep 可能为 0） |
| `estTimeLeft` | 预估剩余秒 |
| `statusMsg` / `errorMsg` / `errCode` | 状态与错误 |
| `subTypeName` | 「文生图」等 |
| `images[]` | 每项 `previewPath`（临时图 URL）、`storagePath`（需拼 `https://liblibai-tmp-image.liblib.cloud/`）、`id`、`imageInfo`（A1111 格式参数文本） |
| `frontCustomerReq.geniusPayload` | **完整提交体 JSON 字符串**，可还原全部参数（含 LoRA） |

**完成判定**：`images[]` 非空 = 出图成功（轮询循环即以它为退出条件）；连续失败 10 次才放弃。

### 4.6 已知风险 / 未验证点（改动前注意）

1. **提交响应结构未实测**：`extractGenerateId()` 依次尝试 `data.generateId / generateId / data.taskId / data.id / data(字符串)`；全部失败时用提交前后任务列表 diff 定位新任务。若真机提交报错，先看日志里 `<<< POST /gateway/sd-api/generate/image` 的完整响应
2. **genius 风格 body 的适用范围**：结构取自用户 FLUX 模型（checkpointId 21501635）的真实任务。普通 SD 底模站点源码走的是另一条扁平字段路径（`prompt/negativePrompt` 平铺 + `frontCustomerReq.overallStore`），**若某底模提交失败，日志对比后可能需要按 baseType 分支构造 body**
3. `result/img/param` 的入参名未破解，参数加载已改用图库条目的 `taskParam`（实测字段齐全）
4. `webid` 来源未完全确认（cookie 可取到就带，取不到不带，实测可通）
5. 模型搜索缺字段会报 `500 系统异常 2000004`，必须带全 `keyword+modelTypeId+subscribeType`

### 4.7 图库 GalleryItem 字段

`id, userId, generateId, generateType, outputId, imageId(带水印URL), originalImageId(原图URL，展示优先), originalImageUrl, imageUrl, width, height, createTime("yyyy/MM/dd HH:mm:ss"), taskParam(完整参数JSON字符串), param(扁平参数JSON字符串), adetailers, hiresFix, collected, createTimeStr`

`taskParam` 解析与 4.4 同构（多出 `checkPointName`、`baseType`、`reviewPrompt` 等字段，`text2img`/`additionalNetwork` 结构一致），复用 `ParamsStore.fromGeniusPayload()`；`taskParam` 为空时回退 `param`（扁平，无 LoRA）。

### 4.8 实测原始样例（登录态真实响应片段，供对照校验）

**账户积分/算力** `GET /api/www/member/account?isApp=false`（chrome-devtools 实测 2026-12-10）：

```jsonc
// code:0, 关键字段（余额在 data.attr 下）：
{
  "data": {
    "accountLevelName": "非会员",       // 会员等级名
    "attr": {
      "usablePower": 7,                // ← 剩余可用积分/算力（页面「可用算力」，UI 主展示）
      "totalPower": 20,                // 总积分
      "usedPower": 13,                 // 已用积分
      "freeUsablePower": 7,            // 免费可用
      "rechargeUsablePower": 0,        // 充值可用
      "totalSpace": 3221225472,        // 云空间（本 app 未用）
      "usedSpace": 932430398,
      "taskCanSubmit": 1
    }
  }
}
// 语义：liblib 把生图额度叫「算力」，数值即用户口中的「积分/点数」。
// 请求头同其他接口（token/webid/cookie），GET 无 body；响应包络 code==0 判定一致。
```

**模型搜索** `POST /gateway/sd-api/model/search` → `{"keyword":"","modelTypeId":5,"subscribeType":1}`：

```jsonc
// code:0, data: 数组（Checkpoint 实测 59 条），条目字段全集：
{
  "auditStatus":1, "baseType":19,            // LoRA baseType=19, Checkpoint=22
  "cover":"https://liblibai-online.liblib.cloud/...jpg",
  "defaultModel":false, "executionScope":"", "hideGenerateInfo":false,
  "isXingliu":0, "modelId":21797743,         // 模型 id
  "modelName":"铃兰.lora", "modelTypeId":5, "modelTypeName":"LORA",
  "modelUuid":"...",                          // 长串（日志里会被脱敏）
  "modelVersionId":23554289,                 // ← 提交 payload 用的是这个
  "modelVersionName":"魔塔flux", "modelVersionUuid":"...",
  "needTriggerWord":false, "nickname":null, "noiseLevel":null,
  "sendStatus":1, "showType":1, "subscribeType":1,
  "suffix":"safetensors", "triggerWord":"",   // LoRA 触发词
  "userId":2639263,
  "versionIntro":"{\"ckpt\":[...],\"cfg\":7,...}",  // 底模推荐参数(JSON字符串)
  "vipUsed":1
}
// 缺参数时: {"code":500,"msg":"系统异常（错误码：2000004）"}
// 无 token 头时: {"code":1100000101,"msg":"非法请求，Token不存在"} http:500
```

**任务列表** `POST /gateway/sd-api/generate/progress/msg/v3` → `{"pageNo":1,"pageSize":5,"bizType":"SD"}`：

```jsonc
// code:0, data: 任务数组（新→旧，含已完成出图的），条目关键字段：
{
  "generateId":"859225147", "generateSubId":"859225147.1",
  "bizType":1, "subType":21, "subTypeName":"文生图",
  "subStatus":2,            // 2=结束; 进行中为 <2 (实测进行中 subStatus=1)
  "percentCompleted":100, "currentSteps":0, "totalStep":0, "estTimeLeft":0,
  "queueStatus":0, "statusMsg":"排队中", "errorMsg":null, "errCode":null,
  "prompt":"...",           // 顶层也带提示词
  "images":[{"id":"1112775030","previewPath":"https://images-wm.liblib.cloud/...",
              "storagePath":"sd-gen-save-img/...png",   // 需拼 https://liblibai-tmp-image.liblib.cloud/
              "imageInfo":"...A1111文本...","pnginfoId":"2129725756861788161",
              "subTypeName":"文生图","saveStatus":1}],
  "frontCustomerReq": {
    "frontId":"7ac5ca3d-...", "windowId":"", "tabType":"txt2img",
    "conAndSegAndGen":"gen",
    "geniusPayload": "{...完整提交体JSON字符串,见4.4...}"
  },
  "executedNodeIds":["text2img:base_model_loader"],  // ComfyUI 节点流水
  "isFavorite":false, "imageList":[...], "audioList":[]
}
```

**图库** `POST /gateway/sd-api/generate/image/history` → `{"pageNo":1,"pageSize":2}`：

```jsonc
// code:0, data: {"list":[...],"total":N,"pageNo":1,"pageSize":2,"offset":0,"hasMore":true}
{
  "id":"2129726544597282817", "userId":"336418",
  "generateId":"859225147", "generateType":21, "outputId":"1112775030",
  "imageId":"https://images-wm.liblib.cloud/sd-gen-save-xxx.png",      // 带水印
  "originalImageId":"https://liblibai-online.liblib.cloud/sd-gen-save-xxx.png", // 原图,展示用
  "originalImageUrl":null, "imageUrl":null, "videoUrl":null,
  "width":2048, "height":2048,
  "createTime":"2026/12/07 07:55:51", "createTimeStr":"...",
  "taskParam":"{\"reviewPrompt\":...,\"bizType\":22,\"checkpointId\":21501635,
                \"checkPointName\":\"...\",\"text2img\":{...},\"additionalNetwork\":[6个LoRA],
                \"generateType\":21,\"triggerWords\":\"...\",\"frontCustomerReq\":{...}}", // 完整参数!
  "param":"{\"generateId\":...,\"prompt\":...,\"negativePrompt\":...,\"samplingStep\":...,
            \"cfgScale\":...,\"seed\":...,\"width\":...,\"height\":...,\"mixModels\":...}", // 扁平兜底,无LoRA
  "adetailers":null, "hiresFix":null, "collected":false
}
// taskParam 与 4.4 提交体同构,额外含: reviewPrompt/bizType/baseType/mode/taskWeight/
// requestId/checkPointIsXl/userId/checkPointHash/showPower/checkpointPath/forwardMetadata/checkPointName
```

### 4.9 接口复验方法（无需本地逆向，浏览器登录态直接探测）

前提：chrome-mcp-server 已连接，浏览器开着 `https://www.liblib.art`（已登录）。用 `chrome_javascript` 工具在 sd 页执行：

```javascript
// 通用 POST 探测（自动带 token/webid/Cookie，和站点 axios 行为一致）
const tk=(document.cookie.match(/(?:^|;\s*)(?:usertoken|liblibai_usertoken)=([^;]+)/)||[])[1]||'';
const wid=(document.cookie.match(/(?:^|;\s*)webid=([^;]+)/)||[])[1]||'';
const H={'Content-Type':'application/json',token:tk,webid:wid};
async function call(path,body){
  const r=await fetch('https://bridge.liblib.art'+path+'?timestamp='+Date.now(),
    {method:'POST',credentials:'include',headers:H,body:JSON.stringify(body)});
  return {s:r.status, j:await r.json()};
}
const res = await call('/gateway/sd-api/model/search',{keyword:'',modelTypeId:5,subscribeType:1});
return {code:res.j.code, msg:res.j.msg, sample:JSON.stringify(res.j.data).slice(0,800)};
```

注意：返回内容含 token/cookie 时会被 MCP 脱敏（`[BLOCKED:...]`），大响应先 `JSON.stringify(...).slice(0,N)` 截断或只返回 `Object.keys`。页面 JS 源码搜索同理：`fetch(chunkUrl).text()` 后字符串匹配，比 DevTools 省事。

### 4.10 预览大图下载（绕过原图会员限制，2026-12-09 chrome-devtools 实测）

**结论**：站点「下载原图」走 `/api/www/img/getDownloadUrl`（`needAiWaterMark=false` 的无水印高清图要会员），
但图库条目的 `originalImageId`（原图裸链）拼 OSS 缩放参数后可**公开下载、无需会员、不需 token**，
且保持原始像素尺寸、体积只有原图几十分之一。这是图库批量下载功能的基础。

**实测数据**（社区图 1080×1920 PNG，浏览器登录态 fetch）：

| URL 形态 | HTTP | 类型 | 体积 | 像素 |
|---|---|---|---|---|
| 原图裸链 `...png` | 200 | image/png | 2357KB | 1080×1920 |
| `?x-oss-process=image/resize,w_2048,m_lfit/format,webp` | 200 | image/webp | 91KB | 1080×1920 |
| `?x-oss-process=image/resize,w_1024,m_lfit/format,webp` | 200 | image/webp | 更小 | 按比例缩小 |

要点：
- `w_2048` **只缩小不放大**：原图小于 2048 时保持原始像素，所以能当「高清预览」用；
- `format,webp` 是体积骤降的关键（PNG→WebP），`x-oss-process` 参数站点白名单域名（`.liblib.cloud`/`.liblib.art`）才生效；
- GIF 不要转 webp（会变静态），只做 `image/resize,w_N,m_lfit`（`ossPreview()` 已处理）；
- 下载时带浏览器 UA + `Referer: https://www.liblib.art/` 防防盗链（AppServices / GalleryDownloader 已带）。

**站点下载接口逆向（备用参考）**：
- `POST /api/www/img/getDownloadUrl`（chunk 5998 模块 1391，函数 `km`/`aj`）：
  body `{fileUrl: <图URL>, mediaType: 1图/2视频, needAiWaterMark: <bool>, detailUuid}`
  → `data.downloadUrl`；站点自身轮询 10 次 × 500ms，超时则回退 `fileUrl` 裸链。
- `checkDownloadModel`（模型下载校验）→ `POST /community/downloadCheck`。
- `POST /api/www/img/orig/download`（端点映射键 `WD`）为原图下载，未实测参数。
- 页面下载按钮逻辑（chunk 5998 模块 75517）：非会员 + 去水印开关 → 弹收费弹窗；否则
  `{originalImageUrl: originalImageId, fileUrl: imageId}` 交给 `getDownloadUrl`。

**注意**：浏览器里 `progress/msg/v3`、`image/history` 等 gateway 接口若返回 `1100000102 Token无效`，
是浏览器登录态过期（站点自身请求也报），与 App 端 token 无关；App 端重新登录即可。

**落地代码**：[GalleryDownloader.kt](app/src/main/java/com/liblib/webui/data/GalleryDownloader.kt)
（候选 URL 逐级回退 + zip 打包 + 全程日志），图库页右上角「多选下载」入口勾选后打包。
打包后**直接存入系统「下载」目录**：`GalleryDownloader.saveToDownloads()` 用
`MediaStore.Downloads`（Android 10+/API 29+ 无需存储权限，`RELATIVE_PATH=Download`，`IS_PENDING` 事务）；
Android 9 及以下或 MediaStore 异常时返回 null，才经 FileProvider
（`file_paths.xml` 的 `gallery_downloads` 路径）走系统分享兜底。

---

## 5. 排障手册

| 症状 | 排查 |
|---|---|
| 提交失败/无任务ID | 日志页搜 `POST /gateway/sd-api/generate/image`，看请求 body 与完整响应 |
| 提示「登录失效」 | 日志搜「检测到登录 Cookie」看 cookie 名单是否含 `usertoken`；重新登录 |
| 模型/LoRA 列表空 | 日志搜 `model/search`，检查是否 `系统异常 2000004`（缺参数）或 token 失效 |
| 进度一直 0% | 日志搜 `progress/msg/v3`，确认 `subStatus`/`percentCompleted` 返回 |
| 图片不显示 | 日志搜 `image/history` 看 URL；Coil 加载失败看 Logcat `Liblib/` |
| 需要给开发者排障 | 日志页 → 导出 → 分享 txt（含全部会话，token 已脱敏） |
