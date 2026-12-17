# 七洛（qiluo）· 轻量管理系统与 AI 游戏平台

> 规则驱动 · 模型协作 · 全程可回放

## 项目简介

七洛（qiluo）把**轻量后台管理系统**与**AI 游戏子系统**放在同一套全栈工程中：

- **轻量管理系统**：RBAC 与动态菜单路由、操作/登录日志、字典与参数、通知公告与已读跟踪、文件上传与对象存储、分层限流、数据清理、数据大屏与多主题配色。
- **八款服务端权威规则游戏**：五子棋、斗地主、飞行棋、大富翁、中国象棋、围棋、跳棋（中国跳棋 / 国际跳棋双形态）与 AI 狼人杀。合法动作、手牌、骰子与随机源、胜负判定全部由服务端规则引擎裁决，客户端只提交“意图”。
- **AI 决策与生成分离**：规则引擎先给出合法候选，文本模型（OpenAI-Compatible）负责公开摘要与倾向，System One 决策协议在候选中选择 `actionId` 并给出概率与置信度，最后由规则引擎复核。模型不可用、额度不足、队列已满或输出非法动作时自动回落到本地策略 `chooseLocal`，绝不阻断对局。
- **受控模型网关与每用户额度账本**：一次调用一次真实请求（无隐式重试、无流式、无工具调用），出站域名白名单，凭证仅支持环境变量引用或 AES-GCM 密文，配合每日调用/Token 额度、RPM、并发上限与 AI 调用监控。
- **文字冒险**：四套内置三章原创剧本（《雾港来信》《星港回声》《青岚行记》《拾光森林》）与自定义私人世界观，先裁决再生成、独立审核、分块正文存储，阅读与回放不产生模型费用。
- **联机与社交**：房间（6 位房间号、公开/私有、准备与自动开局倒计时）、匹配队列、每游戏分榜的天梯/人机排行榜、可筛选历史、跨设备续局、防掉线裁决、好友申请与房间邀请。
- **可回放与几何美学界面**：对局事件与快照支持回放（自动播放、手动暂停、步进、倍速）；游戏空间使用统一圆角标尺、确定性 SVG 几何背景、分层虚拟形象与三套棋盘材质，支持深浅主题与减少动画。

项目**不提供通用 AI 聊天**，也不包含代码生成、Quartz 定时任务、部门/岗位、数据权限、多数据源与服务器监控。

## 界面预览

![游戏广场](docs/screenshots/plaza.png)

| 游戏广场 · 深色主题 | 五子棋 | 中国象棋 |
| :---: | :---: | :---: |
| ![游戏广场 · 深色主题](docs/screenshots/plaza-dark.png) | ![五子棋](docs/screenshots/play-gomoku.png) | ![中国象棋](docs/screenshots/play-xiangqi.png) |
| **围棋** | **中国跳棋** | **国际跳棋** |
| ![围棋](docs/screenshots/play-go.png) | ![中国跳棋](docs/screenshots/play-checkers.png) | ![国际跳棋](docs/screenshots/play-draughts.png) |
| **斗地主** | **飞行棋** | **大富翁** |
| ![斗地主](docs/screenshots/play-doudizhu.png) | ![飞行棋](docs/screenshots/play-aeroplane.png) | ![大富翁](docs/screenshots/play-monopoly.png) |
| **文字冒险** | **AI 狼人杀** | **对局回放** |
| ![文字冒险](docs/screenshots/adventure-play.png) | ![AI 狼人杀](docs/screenshots/detail-werewolf.png) | ![对局回放](docs/screenshots/replay-paused.png) |
| **对局记录** | **联机大厅** | **房间** |
| ![对局记录](docs/screenshots/history.png) | ![联机大厅](docs/screenshots/lobby.png) | ![房间](docs/screenshots/room.png) |
| **排行榜** | **好友** | **设置面板** |
| ![排行榜](docs/screenshots/leaderboard.png) | ![好友](docs/screenshots/friends.png) | ![设置面板](docs/screenshots/settings.png) |

> 截图取自 `npm run dev:mock` 本地模拟模式；画面中的“模拟 / simulated”表示演示数据，不代表真实模型调用或真实对局结果。

## 技术栈

| 端 | 技术 |
| --- | --- |
| 后端 | Spring Boot 3.5.8 · JDK 17 · MyBatis（PageHelper 分页）· Redis（Spring Data Redis + Lettuce） |
| 安全 | Spring Security + JWT（jjwt）· tianai-captcha 1.5.2 多形态验证码 · 分层限流 |
| 存储 | MySQL 5.7 / 8.0 · AWS S3 SDK v2（兼容本地磁盘 / 阿里云 OSS / 腾讯云 COS / MinIO） |
| AI | OpenAI-Compatible 文本模型 · System One 决策协议 · 受控模型网关与 AES-GCM 凭证加密 |
| 前端 | Vue 3.5 · Vite · TypeScript · Naive UI · Pinia · Vue Router · ECharts · Axios |
| 测试与构建 | JUnit 5 · Mockito · Vitest · Vue Test Utils · vue-tsc · Maven 多模块 |
| 接口契约 | 统一 AjaxResult / TableDataInfo / RouterVo，游戏接口契约见 `sql/game-openapi.yaml` |

## 模块结构

| 模块 | 职责 |
| --- | --- |
| `qiluo-common` | 通用层：常量、异常、注解、工具类、统一响应与分页封装、Excel/文件上传工具、游戏契约与 SPI（`common.game`） |
| `qiluo-framework` | 框架层：Spring Security 认证鉴权、JWT 过滤器、多形态验证码、AOP 操作日志/限流、对象存储客户端、Redis 配置、模型网关与出站安全（`framework.game`） |
| `qiluo-system` | 系统业务层（用户/角色/菜单/字典/参数/日志/文件/存储配置/清理）与游戏业务层（`system.game` 规则引擎、冒险、联机、天梯、好友） |
| `qiluo-admin` | Web 入口：启动类 `QiluoApplication`、所有 Controller、`application.yml`、验证码背景图资源 |
| `qiluo-ui` | 前端应用：动态路由、Naive UI 按需引入、管理系统页面与游戏空间页面 |

## 快速开始

### 1. 初始化数据库

项目提供单一的完整安装脚本 `sql/qiluo.sql`（33 张表：15 张 `sys_*` 系统表 + 18 张 `game_*` 游戏表，并包含全部菜单、`game_player` 角色授权与 12 个游戏配置键）：

```bash
mysql -uroot -p -e "CREATE DATABASE IF NOT EXISTS qiluo_ai_games_db DEFAULT CHARACTER SET utf8mb4 COLLATE utf8mb4_general_ci"
mysql -uroot -p qiluo_ai_games_db < sql/qiluo.sql
```

> **注意**：`sql/qiluo.sql` 含 `DROP TABLE`，仅用于**全新空库**安装，严禁在已有数据的库上重跑；导入前请先备份。若数据库名称或连接地址不同，请同时调整 `QILUO_DB_URL`。

### 2. 配置环境变量

`application.yml` 未给数据库密码与 JWT 密钥提供默认值，**缺失时后端会拒绝启动**：

```bash
export QILUO_DB_PASSWORD=...          # 必填
export QILUO_TOKEN_SECRET=...         # 必填，JWT HS512 密钥（长度足够）

# 常用可选
export QILUO_DB_URL='jdbc:mysql://localhost:3306/qiluo_ai_games_db?useUnicode=true&characterEncoding=utf8&zeroDateTimeBehavior=convertToNull&useSSL=true&serverTimezone=UTC'
export QILUO_DB_USER=root
export QILUO_REDIS_HOST=localhost
export QILUO_REDIS_PORT=6379
export QILUO_REDIS_PASSWORD=
export QILUO_PROFILE=D:/qiluo/uploadPath

# 游戏模型出站安全与凭证（按需）
export QILUO_GAME_ALLOWED_ORIGINS=        # 允许的 HTTPS 源站
export QILUO_GAME_PRIVATE_ORIGINS=        # 显式放行的非 HTTPS/私网源站
export QILUO_GAME_MASTER_KEY=             # 模型凭证 AES-GCM 主密钥（Base64 32 字节）
# 模型凭证环境变量名必须以 QILUO_GAME_MODEL_ 开头
```

不要把真实凭证提交到仓库；`.env.local`、`application-local.yml` 与证书私钥已在 `.gitignore` 中忽略。

### 3. 后端打包与启动

在 `qiluo` 目录执行：

```bash
mvn package
# 产物：qiluo-admin/target/qiluo-admin.jar
java -jar qiluo-admin/target/qiluo-admin.jar
```

或在 IDE 中直接启动 `QiluoApplication`，默认端口 `8080`。

### 4. 前端启动与构建

在 `qiluo-ui` 目录执行：

```bash
npm i
npm run dev
# 访问 http://localhost:5173，开发环境 /dev-api 代理到 http://localhost:8080 并去掉前缀

npm run build
# 先 vue-tsc 类型检查再 vite 构建，产物在 qiluo-ui/dist
```

Node 版本要求：`^22.18.0 || >=24.12.0`。

### 5. 本地模拟模式（无需后端 / 数据库 / 模型）

```bash
cd qiluo-ui
npm run dev:mock
```

访问 `http://127.0.0.1:5173`，演示账号 `mock-player` / `mock-admin`，演示密码 `mock123`（模拟模式登录页已预填）。模拟模式覆盖登录、游戏广场与八款游戏、冒险、模型管理、监控、联机大厅/房间/匹配/排行榜/历史、好友与房间邀请等接口，响应带 `simulated: true` 标记；它**不是**真实后端或真实模型的替代品，生产构建显式拒绝 mock 模式。

### 默认账号

| 账号 | 密码 | 说明 |
| --- | --- | --- |
| admin | admin123 | 超级管理员（初始密码由 `sql/qiluo.sql` 初始化，仅用于初始环境，首次登录后请立即修改密码） |

普通用户需要由管理员在【系统管理 → 用户管理】中分配 `game_player` 角色后，才能看到游戏空间菜单。

## 核心能力

### 八款服务端权威规则游戏

| 游戏 | 类型 / 变体 | 规则与实现要点 |
| --- | --- | --- |
| 五子棋 | `GOMOKU` | 15×15 自由规则，连五获胜；选点放大镜与键盘导航 |
| 斗地主 | `DOUDIZHU` | 3 人叫分/出牌，叫分 0–3；底牌、手牌与胜负均由服务端持有 |
| 飞行棋 | `AEROPLANE` | 掷骰、起飞、行进与终局流程；骰子点数只由服务端生成 |
| 大富翁 | `MONOPOLY` | 2–4 人、40 格、28 张地契、8 个地产组；完整经营与破产结算，规则版本 `monopoly-qiluo-classic-v1` |
| 中国象棋 | `XIANGQI` | 10×9、32 子、红先；马腿象眼、九宫河界、炮架、将帅照面与自陷将军；规则版本 `xiangqi-qiluo-classic-v1` |
| 围棋 | `GO` | 9 / 13 / 19 路；提子、禁自杀、简单劫、虚着、认输与数子（白贴 6.5 目）；规则版本 `go-qiluo-v1` |
| 跳棋 | `CHECKERS` | 中国跳棋（六角星盘）与国际跳棋（8×8、强制吃子、连吃、升王）双变体；规则版本 `checkers-qiluo-v1` |
| AI 狼人杀 | `WEREWOLF` | 6 / 8 人局（1 真人 + 5–7 AI）；身份、查验、药水与夜间目标仅存服务端；规则版本 `werewolf-qiluo-v1`；多人联机暂未开放 |

所有游戏共用 `game_match` / `game_move` / `game_ai_job` 与乐观锁、幂等命令、租约恢复；对局状态经 `GameEngine.view(state, seat)` 白名单投影，玩家视角看不到其他席位手牌与随机源。

### AI 决策与受控模型网关

- **决策与生成分离**：支持混合决策（`HYBRID`）、纯文本（`TEXT_ONLY`）与纯决策（`DECISION_ONLY`）协作模式。规则引擎生成合法候选，文本模型输出公开摘要与倾向，System One 决策在候选中选择 `actionId` 并给出概率与置信度，规则引擎再次校验并落库；模型只返回 `actionId/summary/probabilities/confidence`，不能提交动作或修改权威状态。
- **本地策略兜底**：无可用模型、额度不足、并发/队列已满、超时或答案非法时自动回落到 `GameEngine.chooseLocal`；本地策略只读取当前席位公开视图，不消耗模型额度。
- **受控网关**：模型请求经 `ModelGateway` / `GameModelGateway`，单请求总期限 50 秒、响应上限 1 MB、禁止 SSE/流式、禁止隐式重试与工具调用、禁止重定向；出站源站须在部署级白名单内。
- **凭证安全**：凭证只允许 `env:QILUO_GAME_MODEL_*` 环境变量引用或 AES-GCM 密文（主密钥 `QILUO_GAME_MASTER_KEY`，AAD `qiluo-game-v1`）；管理接口不回显明文（掩码 `********`），模型管理接口不写操作日志，调用审计由脱敏的 `game_ai_call` 承担。
- **额度与监控**：以 `game_ai_usage_daily` 日账本为准，先锁用户、再锁日账本、再锁对局/任务；管理员测试与游戏任务共享并发上限，管理页可查看调用监控与调整额度。
- **AI 托管（Autopilot）**：可让个人智能体代替人类席位操作，由可见页面逐回合请求推进，服务端不在后台自动续托管回合；关闭托管会取消在途托管任务并退还尚未发起的预留。

### 中国象棋：楚河汉界

- **完整基础规则**：10×9、32 子、红先；马腿象眼、九宫河界、炮架、将帅照面与自陷将军均由服务端裁决，将死和困毙均判负。
- **回合与终局**：单方长将判负，双方长将及其余三次重复局面判和，每方 60 着无吃子自然限着；支持认输、中文棋谱、断线续局与回放。未实现赛事规则中的捉/兑/献/闲细分裁判，不声称赛事认证。
- **操作**：选子 → 服务端合法落点 → 预览 → 确认；棋盘可翻转，棋字始终正向，支持键盘与手机放大选点。

### 围棋、跳棋与 AI 狼人杀

- **围棋**：9 / 13 / 19 路由开局变体决定（目录白名单校验）；提子、禁自杀、简单劫、虚着、认输与终局数子全部由 `GoEngine` 裁决；合法落点只对当前席位投影。
- **跳棋**：中国跳棋（17×17 六角星盘、10 枚弹珠、400 手判和）与国际跳棋（8×8、强制吃子、连吃、升王即停、80 手静默判和）；路径合法性、吃子与胜负由 `CheckersEngine` 裁决，客户端按服务端给出的合法路径逐点延长后提交。
- **AI 狼人杀**：夜晚按狼人袭击 → 预言家查验 → 女巫用药三个子阶段依次进行，每个子阶段只有一名行动者；白天按座位轮流发言后投票，票数唯一最高者放逐。AI 夜间与投票直接使用本地策略（不消耗模型额度），AI 发言正文来自校验后的文本模型摘要；玩家出局后默认暂停付费 AI 回合，确认继续观战才恢复。

### 文字冒险：万象故事

- **入口**：`/game/adventure/create` 工坊与 `/game/adventure/play/:id` 阅读器，均为隐藏动态路由；读取、开局、行动、放弃沿用 `game:match:query|play`。
- **剧本**：内置《雾港来信》《星港回声》《青岚行记》《拾光森林》四套原创三章故事，也可填写私人世界名称、题材、主角、世界观与排除项。
- **玩法**：章节正文、目标、3–4 个行动选项和最多 300 字自由行动；服务端先解释意图并裁决资源、线索与进度，再生成与审核正文。模型不能直接修改物品、生命或胜负。
- **费用与恢复**：生成与独立审核共享每日额度、RPM 与并发上限；阅读、刷新、背包和回放不调用模型。任务有 50 秒租约，迟到或放弃后的回答不会推进剧情，恢复不重复收费。
- **边界**：`CUSTOM` 必须启用可用文本模型，内置剧本可关闭模型走内建文本；正文按 seq 分页存于 `game_adventure_content`，不把历史全文塞进每个快照。内容审核与来源标识已在代码层预留，但公开上线仍需另行完成出版审批、实名防沉迷、生成式 AI 备案/安全评估与生成内容标识，不能把“18+”或私人剧本当作豁免。

### 大富翁：海湾大亨

- **经典经济**：2–4 人（1 位真人 + 1–3 位 AI）、40 格、28 张地契、8 个地产组，每人 1500 游戏币；经过出发港领取 200，最后存活玩家获胜。
- **完整经营链路**：购买、轮流竞拍、均匀建拆、酒店、有限建筑库存、多资产/现金/出狱卡交易、抵押解押、监狱、机会/社区卡、债务救援、破产继承与银行拍卖。
- **数字版规则**：所得税固定 200、奢侈税 100、停车无奖励池、自动收租；玩家在管理窗口顺序经营，竞拍退出后本场不可重入。原回合归属与当前决策席位分开，拍卖与交易可自然交接给人类。
- **资金精度**：接口金额为百分之一游戏币的整数（例如 750 表示 7.50）；抵押转入费用与后续解押利息分别结算。游戏币不关联充值、提现或真实资产。
- **实现边界**：规则版本为 `monopoly-qiluo-classic-v1`；当前回放一次加载完整快照，尚未做长局分页优化。模型连通、完整浏览器对局与长局性能需另行验收。

核心实现位于 `qiluo-system/src/main/java/com/qiluo/system/game/engine/Monopoly*.java`，前端位于 `qiluo-ui/src/components/game/Monopoly*`，接口字段与动作白名单见 `sql/game-openapi.yaml`、`GameContracts.java` 与前端 `src/types/game.ts`。

### 联机大厅、匹配与排行榜

- **入口与权限**：`/game/lobby`（联机大厅，`game:plaza:list`）、`/game/leaderboard`（排行榜，`game:plaza:list`）与隐藏路由 `/game/room/:id`（房间，`game:match:play`）；菜单与授权由 `sql/qiluo.sql` 初始化。
- **房间与匹配**：6 位房间号（保留前导 0）、公开/私有房间、准备=参加下一局、只带入在场且已准备的成员、房主转移/解散；匹配为“即到即配 + 积分最近优先”，配对成功自动创建房间并进入 10 秒倒计时，后台成员不参与配对也不被自动开局带入。轮询即在场心跳（大厅 4 秒、房间/队列 3 秒、对局 2 秒），隐藏页面降频到约 15 秒且不判离线。
- **多人对局**：`game_match` 仍是唯一对局行，`game_match_player` 记录真人参与者；访问闸口接受 owner 或参与者，视图恒按请求者席位投影。AI 补位、掉线代管与回合超时代走一律只用本地规则策略（`chooseLocal`），由可见页面的 `ai-turns` 同步执行，不创建模型任务、不计费；服务端不在后台自动推进任何回合。
- **裁决**：2 名真人时一方离线 120 秒或主动退出即判负（双方同时掉线判中止不计分）；≥3 人局离开转系统代管、回来即接管；同一席位累计 3 次回合超时视同离开；全员离线 10 分钟作废；超时只代走、不判负。旧存档没有 `arena` 字段，永不自动超时。狼人杀多人暂不开放（大厅置灰并注明“联机修复中”）。
- **天梯积分**：成对 Elo `elo-pair-k32-v1`（K=32、S=400、新号 1200、下限 100、整数零和）；仅“至少 2 名真人且存在跨阵营真人对手”的联机局计分，同阵营真人不互相转分，AI 不入列；上榜门槛 5 场计分局，同一对手每日最多 5 场计分局（逐对跳过，可配置为 0 不限）。
- **历史与会话**：`GET /game/history` 服务端分页并按游戏/状态/结果/模式/关键词筛选，`GET /game/history/stats` 区分人机与联机桶；`GET /game/sessions` 返回全部进行中对局供“继续对局”。在场信息存 Redis、可续期只看数据库 `update_time`（单人 14 天、多人 24 小时、全员离线 10 分钟），Redis 丢失按“全部在线”处理，绝不误判代管或判负。

### 好友与房间邀请

- **入口与权限**：`/game/friends`（好友页，菜单 `path=friends`，读端点复用 `game:plaza:list`，写端点复用 `game:match:play`，不新增权限字符/配置键/操作日志）。侧边栏「好友」与大厅顶部「好友」入口共享红点角标（待处理收到的好友申请 + 有效房间邀请；30 秒静默轮询，写操作后立即刷新）。
- **好友关系（申请—同意）**：按昵称模糊或纯数字 `user_id` 精确搜索启用账号（排除自己；只返回昵称、头像、`userId` 与关系四态；最多 20 条并提示截断；使用 `ESCAPE '!'` 按字面匹配通配符）；支持申请、同意、拒绝、撤回与删除好友（双向删关系并清理双方待处理申请与互发邀请，不影响当前房间与在途对局）；上限 200 好友 / 各 100 待处理申请与邀请。
- **房间邀请**：房主与房间成员可在房间页向好友发送邀请（同一房间同一被邀请人仅一条待处理）；被邀请人同意后复用 `RoomService.joinLocked` 加入（座位分配、新成员加入重置准备、一人一联机上下文与满员/开局校验）；占用 409 保留邀请，房间已满/已开局/解散/非好友则关闭邀请并返回原因；仅邀请人或房主可撤回。
- **活动状态**：无全局在线心跳，仅展示 `IDLE` 空闲 / `IN_ROOM` 房间中 / `IN_QUEUE` 匹配中 / `IN_MATCH` 对局中（由现有房间成员、匹配队列与联机对局表按阈值批量推断）；不显示房间号、对手或登录信息。
- **数据与锁**：3 张表 `game_friend`（双向各一行）/ `game_friend_request` / `game_room_invite` 仅存待处理或当前关系，终态即删、无 `status` 列、无外键、不参与清理；写操作统一锁序 `sys_user(user_id 升序) → game_room → 关系/申请/邀请行`。

### 游戏空间视觉与对局回放

- **界面语言**：游戏空间（广场、详情、对局、文字冒险、智能体、对局记录、联机大厅、房间、好友、排行榜）统一圆角标尺与几何美学；席位使用分层 SVG 鲸鱼娘虚拟形象（设置中可开关、调整大小）；棋盘支持木纹经典/青石冷玉/夜空星局三套材质与背景透明度调节，并提供减少动画与调试模式开关。
- **几何背景**：`qiluo-ui/src/components/game/GeoScape.vue` 以确定性 SVG 输出广场横幅与各游戏专属抽象几何构图（同心圆弧、斜切色带、菱形、移动轨迹、点阵、星盘、罗盘、月牙山形等）；各游戏按场景语义色叠加盘面色调。
- **各游戏棋盘**：五子棋角部扇形与星位光环；中国象棋河界徽记与四角回纹折角；围棋同心星轨盘面与几何棋子罐；中国跳棋双方阵地凸包着色与星盘辐条；国际跳棋主题自适应棋子与王冠；飞行棋虚线机场框与圆角航格；斗地主几何牌桌与扇形牌背；大富翁中央蓝图网格与同心圆环；狼人杀夜蓝月色场景。
- **历史对局回放**：回放弹窗支持自动播放与手动暂停——独立的「暂停」按钮（仅播放中可用），播放按钮按状态显示「自动播放 / 播放中 / 继续播放 / 重新播放」，状态栏显示「待播放 / 播放中 / 已暂停 / 已到结尾」；空格键切换播放/暂停，拖动进度条、点击时间线或上一步/下一步都会立即暂停自动播放。
- **多主题与布局**：谷歌风 / 极简 / 极客 / 小清新四套主题预设与自定义主色，支持深浅模式、字号、侧边栏、标签页与页脚设置；颜色通过 `--ql-*` CSS 变量统一管理。

## 测试与验证

后端测试位于 `qiluo-{system,framework,admin}/src/test/java`，使用 JUnit 5 + Mockito 与内存替身，不启动应用、不连接 MySQL/Redis/真实模型，覆盖规则引擎不变量、冒险剧本与模型输出校验、额度与计费、叙事任务恢复、好友锁序与有效邀请、房间/匹配/掉线裁决/积分零和、模型出站安全与 MVC 权限契约等。前端测试使用 Vitest + Vue Test Utils，覆盖 mock 服务与插件、各游戏棋盘交互、冒险工坊/阅读器、联机大厅/房间/排行榜/历史/好友与页面组合式逻辑。

```bash
# 后端（在 qiluo 目录）
mvn test
mvn package                 # 编译 + 测试 + 打包，产物 qiluo-admin/target/qiluo-admin.jar

# 前端（在 qiluo-ui 目录）
npm run type-check
npm run test
npm run build
```

> 本仓库没有 Playwright E2E 用例与配置，`npm run test:e2e` 仅保留脚本名，不作为质量门禁；真实测试以 `mvn test` 与 `npm run test` 为准。

## 对象存储与文件上传

- 存储配置预置于 `sys_oss_config` 表的 4 行记录：`local`（默认，免配置）、`aliyun`、`tencent`、`minio`。
- `local` 模式将文件落盘到 `qiluo.profile`（默认 `D:/qiluo/uploadPath`），经 `/profile/upload/**` 静态映射访问。
- 使用云存储 / MinIO：在【系统管理 → 存储配置】中填写 `endpoint`、`access_key`、`secret_key`、`bucketName` 并设为默认即可；`secret_key` 回显掩码 `******`，编辑时保持掩码不会覆盖真实密钥。
- `sys_file` 只保存相对 key 与文件类型等元数据，访问地址按当前默认存储动态签发；生产环境建议通过环境变量等安全方式注入密钥，避免明文入库。
- 通用上传/下载端点 `/common/upload|download` 已接入按钮级权限 `system:file:upload|download`。

## 验证码

- 后端提供两段式登录验证码接口 `GET /captcha/generate` 与 `POST /captcha/check`；限流触发的验证码验证走 `POST /captcha/verify`。
- 前端 `qiluo-ui/src/utils/captcha/CaptchaPanel.vue` 按 `sys.account.captchaEnabled` 与 `sys.account.captchaTypes` 渲染拖拽三变体（`SLIDER` / `ROTATE` / `CONCAT`）或文字点选（`WORD_IMAGE_CLICK`）；背景图位于 `qiluo-admin/src/main/resources/captcha/bg`（bg1 ~ bg6.jpg）。

## 相对参考框架的差异清单

**已移除：**

- 代码生成（gen 模块与 `gen_*` 表）
- 定时任务（Quartz 模块与 `sys_job` 表；项目仅保留 Spring 原生轻量调度）
- 部门 / 岗位（dept / post 模块与 `sys_dept`、`sys_post` 表；`sys_user.dept_id` 仅预留字段）
- 数据权限（`@DataScope` 注解、data_scope 过滤与部门树关联列）
- 多数据源（Druid / dynamic-datasource，改用 Spring Boot 默认 HikariCP 单数据源）
- 服务器监控（Server / oshi；监控菜单仅保留缓存监控、在线用户与数据清理等）
- 旧 AI 对话（`qiluo-ai` 模块与 `ai_*` 三表、SSE 流式对话链路）

**已回补 / 新增：**

- 通知公告：`/system/notice` CRUD（Markdown 内容）+ 首页公告展示与已读跟踪（`sys_notice_read`）
- 数据大屏：ECharts 可视化页面（`GET /dashboard/screen`）
- 数据清理：`CleanupHandler` SPI 扩展点 + 每日 04:00 定时清理（保留天数存 `sys_config`，键 `sys.cleanup.<key>`）
- 分层限流：IP 黑白名单 + 用户/IP 双 scope 阶梯裁决 + 验证码/封禁阈值
- 多主题配色：四预设 + 自定义主色派生，纯前端持久化（localStorage）
- AI 游戏子系统：八款规则游戏、受控模型网关、额度账本、AI 监控、文字冒险、联机、排行、好友与回放

**配置开关控制（默认关闭）：**

- 开放注册：`POST /register` 匿名接口 + 登录页注册入口，由参数 `sys.account.registerEnabled`（true/false）控制；注册仅插 `sys_user` 单表不挂角色，角色由管理员后续分配。
- 站点名称 / 浏览器标题：参数 `sys.site.name`、`sys.site.title`，经匿名接口 `GET /site/config` 下发，登录页 / 侧边栏 / 标签页标题动态渲染。

**保留：**

- POI 4.1.2：`@Excel` 注解 + `ExcelUtil` 的 Excel 导入导出能力完整保留，用户/角色/日志等列表页仍可导出。
- 文件按钮级权限：文件查询/上传/下载/删除（`system:file:query|upload|download|remove`），通用端点 `/common/upload|download` 同样纳入 `system:file:*` 权限控制。

## 扩展指引

### 新增游戏 / 冒险 / 模型协议

- **新增棋类**：实现 `GameEngine` 并在 `GameEngines` 注册，补充 `GameRuleVersions.current`、前端 `GameType`、目录元数据、菜单与测试；若要支持联机，还需在 `MultiplayerGames` 注册人数、变体、`turnSeconds` 并实现/覆盖 `outcomes`、`sides`。不要改 `GameServiceImpl` 的通用编排，也不要为联机另建对局表。
- **新增冒险剧本**：在 `AdventureScripts` 增加固定 `ScriptId` 与三章安全骨架，补充规则可达性测试；不要新增叙事引擎注册项，也不要绕过 `AdventureValidator` 的实体引用、选项可达与奖励范围校验。
- **新增模型协议**：实现 `ModelGateway` 分支前先改契约与安全边界（`GameContracts.ModelInput` 的枚举、`GameModelSecurity` 白名单、`ModelGateway.Result`），并补充 HTTP、截止时间与凭证测试。

### 回填部门 / 岗位

`sys_user.dept_id` 字段已预留（可空、含 `idx_dept_id` 索引），前后端均不做强依赖。如需恢复部门/岗位能力，可参考同类管理框架的 dept / post 设计，按 qiluo 的模块边界加回：

1. 后端在 `qiluo-system` 补充 dept/post 的 domain、mapper、service（如需补建 `sys_dept` / `sys_post` 表），在 `qiluo-admin` 加对应 Controller。
2. 前端在 `qiluo-ui` 增加页面与 `src/api/system.ts` 接口封装。
3. 追加菜单与权限字符的 `sys_menu` SQL（权限字符命名沿用 `system:dept:*` 风格即可）。

## 已知限制

- AI 狼人杀多人联机暂不开放（夜间 `state.turn` 会暴露角色持有者，待修复），大厅置灰并注明“联机修复中”。
- 中国象棋未实现赛事规则中的捉/兑/献/闲细分裁判，不声称赛事认证。
- 联机没有回合超时判负（只有本地策略代走）、没有观战视角切换、房间踢人/聊天/密码/改设置、赛季与积分衰减。
- 同一出口 IP 多账号联机可能触发分层限流（用户 96/分验证码、144/分封禁）；前端按瞬时故障退避，不修改限流器。
- 6 位房间号可枚举（加入失败由分层限流兜底），不设房间密码。
- 回放与 `hostedSteps` 只统计最近 100 步；历史列表只保留最近 90 天（保留天数可配置）。
- 多人大富翁仅在存活席位 ≤ 1 时终局；全部真人破产但仍有多个 AI 存活时不会额外提前结算。
- 好友系统：失效好友申请/邀请以读过滤 + 惰性清理为主（房间删除/开局/解散路径未挂删邀请，孤儿行不显示但仍占 100 上限）；`presence` 是由房间/队列/对局推断的联机活动状态，不代表登录在线。
- 文字冒险已预留内容审核与生成来源标识，但尚未完成出版审批、实名防沉迷、生成式 AI 备案/安全评估与内容标识等公开上线合规能力。
- 大富翁长局回放一次加载完整快照，尚未做分页优化；模型连通与真实浏览器完整对局需在配置真实后端与模型后另行验收。

## 分支与贡献

- **`main`**：开源稳定分支，只保留可公开的代码与资料，不得包含真实密钥、个人凭证或内部协作文件；仅在 `dev` 验证并确认后合入与推送远程。
- **`dev`**：开发主分支，日常开发与功能整合以此为准；功能/修复分支（`feat/*`、`fix/*`）从 `dev` 切出，完成后合回 `dev`。
- **凭证约束**：`application.yml` 中数据库密码与 JWT 密钥只以环境变量占位符出现（无默认值）；`.env.local`、`application-local.yml`、证书私钥、真实模型凭证与内部参考/协作目录均已忽略，不得入库。
- **发布流程**：功能分支 → `dev` 集成验证（后端 `mvn package`、前端 `npm run test && npm run build`）→ 确认无误后合并到 `main` → 推送远程。

## 许可证

本项目基于 [MIT License](LICENSE) 开源，版权归 nyx-1037/qiluo 所有。
