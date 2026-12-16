# 七洛管理系统轻量框架（qiluo）

## 项目简介

七洛（qiluo）包含轻量管理系统与 AI 游戏子系统：保留 RBAC、动态菜单路由、日志、字典参数、文件上传等能力，并提供五子棋、斗地主、飞行棋、大富翁、中国象棋、围棋、跳棋、AI 狼人杀八款规则游戏，以及支持私人世界观与原创剧本的 LLM 文字冒险。游戏采用服务端规则引擎、个人智能体、受控模型调用、每用户额度与可回放对局；另提供联机大厅（房间与匹配）、按游戏分榜的天梯/人机排行榜、可筛选的对局历史与跨设备恢复的在线会话、好友与房间邀请。游戏空间使用统一圆角标尺与几何美学视觉体系（分层 SVG 虚拟形象、三套棋盘材质与背景透明度、各游戏场景化几何棋盘）。不提供通用 AI 聊天，不包含代码生成、Quartz任务管理、部门岗位、数据权限、多数据源和服务器监控。

- 后端：Maven 多模块，包名 `com.qiluo`，统一接口协议（AjaxResult / TableDataInfo / 动态路由 RouterVo）
- 前端：`qiluo-ui` 单页应用（Vue 3.5 + Naive UI），接口统一走 `/dev-api` 前缀代理
- 扩展能力：通知公告（Markdown 渲染 + 已读跟踪）、数据大屏、可配置保留期的数据清理、多主题配色

## 技术栈

| 端 | 技术 |
| --- | --- |
| 后端 | SpringBoot 3.5.8 · JDK 17 · MyBatis（mybatis-spring-boot-starter + PageHelper 分页）· Redis（Spring Data Redis + Lettuce） |
| 安全 | Spring Security + JWT（jjwt）· tianai-captcha 1.5.2 滑块验证码 |
| 存储 | MySQL 5.7 / 8.0 · AWS S3 SDK v2（对象存储，兼容本地磁盘 / 阿里云 OSS / 腾讯云 COS / MinIO） |
| 文档导出 | Apache POI 4.1.2（Excel 导入导出，保留） |
| 前端 | Vue 3.5 · Vite · TypeScript · Naive UI · Pinia · Vue Router · ECharts · Axios |

## 模块结构

| 模块 | 职责 |
| --- | --- |
| `qiluo-common` | 通用层：常量、异常、注解、工具类、统一响应与分页封装、Excel/文件上传工具 |
| `qiluo-framework` | 框架层：Spring Security 认证鉴权、JWT 过滤器、滑块验证码、AOP 操作日志、对象存储客户端（SPI + S3/本地实现）、Redis 配置 |
| `qiluo-system` | 系统业务层：用户/角色/菜单/字典/参数/日志/文件/存储配置的 domain + mapper + service |
| `qiluo-admin` | Web 入口：启动类 `QiluoApplication`、各业务 Controller、`application.yml` 配置、验证码背景图资源 |
| `qiluo-ui` | 前端应用：动态路由 + Naive UI 按需引入，登录/首页大屏/系统管理/系统监控页面 |

## 快速启动

1. **建库导库**：MySQL 5.7 / 8.0 全新库可直接执行一体化脚本 `sql/qiluo.sql`（33 张表：15 张系统表 + 18 张 `game_*` 表、全部游戏菜单、`game_player` 授权与 12 个游戏配置键），或按旧流程在旧基础库上依次执行 `sql/upgrade_ai_game.sql`（游戏表、菜单和角色）、`sql/upgrade_adventure.sql`（叙事任务列、正文分块表与冒险路由）、`sql/upgrade_lobby.sql`（联机房间/匹配/参与者/天梯统计 7 张表、9 个配置键与 3 个大厅菜单）、`sql/upgrade_friends.sql`（3 张好友表 + 「好友」菜单与 `game_player` 授权，不新增权限字符与配置键）。已有库的部署顺序固定为：**停旧后端 → `upgrade_ai_game.sql` → `upgrade_adventure.sql` → `upgrade_lobby.sql` → `upgrade_friends.sql` → 部署新后端**；缺 `upgrade_lobby.sql` 时 `/game/lobby/**`、`/game/leaderboard`、`/game/history*` 与 `/game/sessions` 会因缺表返回 500；缺 `upgrade_friends.sql` 时只有 `/game/friends/**` 与房间邀请端点因缺表返回 500，既有大厅/房间/对局接口不受影响。**`qiluo.sql` 含 DROP TABLE，严禁在已有库重跑；全部 SQL 只以静态文件交付，须停旧后端后由人工逐次确认执行。**
2. **配置环境变量**：以 `qiluo-admin/src/main/resources/application.yml` 为准，数据库密码与 JWT 密钥必须通过 `QILUO_DB_PASSWORD`、`QILUO_TOKEN_SECRET` 提供（**无默认值，缺失时后端拒绝启动**）；连接配置使用 `QILUO_DB_URL/QILUO_DB_USER` 与 `QILUO_REDIS_*`。不要把真实凭证提交到仓库。
3. **后端打包**：项目根目录执行 `mvn package`，产物为 `qiluo-admin/target/qiluo-admin.jar`，运行 `java -jar qiluo-admin/target/qiluo-admin.jar`（或 IDE 直接启动 `QiluoApplication`），默认端口 `8080`
4. **前端启动**：`qiluo-ui` 目录执行 `npm i && npm run dev`，访问 `http://localhost:5173`；开发环境 `.env.development` 中 `VITE_APP_BASE_API=/dev-api`，由 vite 代理到 `http://localhost:8080`（转发时自动去掉前缀）
5. **前端生产构建**：`npm run build`（先 `vue-tsc` 类型检查再 vite 构建），产物在 `qiluo-ui/dist`

## AI 游戏与大富翁

游戏广场提供五子棋、斗地主、飞行棋、大富翁（`MONOPOLY`）、中国象棋（`XIANGQI`）、围棋（`GO`）、跳棋（`CHECKERS`）、AI 狼人杀（`WEREWOLF`）与文字冒险（`ADVENTURE`）。普通用户需由管理员分配 `game_player` 角色；棋类继续复用 `game:plaza:list`、`game:match:query|play` 等权限，新增三款游戏同样不需要独立表、菜单或模型网关；文字冒险使用独立的 `/game/adventures` 接口与两个隐藏路由，但共享身份、额度、模型安全与对局归属。联机大厅、排行榜与房间页复用同一组权限字符，不新增权限词汇。

### 围棋、跳棋与狼人杀（服务端权威）

- **围棋 `go-qiluo-v1`**：9 / 13 / 19 路由开局变体决定（目录白名单校验）；提子、禁自杀、简单劫、虚着、认输与终局数子（白贴 6.5 目）全部由 `GoEngine` 裁决；合法落点只对当前席位投影，模型上下文额外附带紧凑棋盘文本。
- **跳棋 `checkers-qiluo-v1`**：中国跳棋（17×17 六角星盘，10 枚弹珠，400 手判和）与国际跳棋（8×8、强制吃子、连吃、升王即停、80 手静默判和）双变体；路径合法性、吃子与胜负由 `CheckersEngine` 裁决，客户端只按服务端给出的合法路径逐点延长后提交。
- **AI 狼人杀 `werewolf-qiluo-v1`**：6 / 8 人局由开局变体决定；身份、查验、药水、夜间目标与怀疑度只保存在服务端私有对象，按席位投影 `you` 与合法动作。夜晚按狼人袭击 → 预言家查验 → 女巫用药三个子阶段依次进行，每个子阶段只有一名行动者；白天按座位轮流发言后投票，票数唯一最高者放逐。AI 夜间与投票直接使用本地策略（不消耗模型额度），AI 发言正文来自已校验的文本模型摘要；玩家出局后默认暂停付费 AI 回合，确认继续观战才恢复。
- **共同约束**：三款游戏都复用 `game_match`/`game_move`/`game_ai_job` 与乐观锁、幂等命令、租约恢复；模型只能从服务端候选中选择，模型不可用、额度不足或队列已满时由本地策略接管。

### 中国象棋：楚河汉界

- **完整基础规则**：10×9、32 子、红先；马腿象眼、九宫河界、炮架、将帅照面与自陷将军均由服务端裁决，将死和困毙均判负。
- **回合与终局**：单方长将判负，双方长将及其余三次重复局面判和，每方 60 着无吃子自然限着；支持认输、中文棋谱、断线续局与回放。未实现赛事规则中的捉/兑/献/闲细分裁判，不声称赛事认证。
- **操作**：选子 → 服务端合法落点 → 预览 → 确认；棋盘可翻转，棋字始终正向，支持键盘与手机放大选点。模型只从合法候选选择，超时或额度不足由本地搜索接管。

### 联机大厅、匹配与排行榜（2026-12-13）

- **入口**：`/game/lobby`（联机大厅，`game:plaza:list`）、`/game/leaderboard`（排行榜，`game:plaza:list`）与隐藏路由 `/game/room/:id`（房间，`game:match:play`）；菜单由 `sql/upgrade_lobby.sql` 幂等插入并授予 `game_player`。
- **房间与匹配**：6 位房间号（保留前导 0）、公开/私有房间、准备=参加下一局、只带入在场且已准备的成员、房主转移/解散；匹配为“即到即配 + 积分最近优先”，配对成功自动创建房间并进入 10 秒倒计时，后台成员不参与配对也不被自动开局带入。轮询即在场心跳（大厅 4 秒、房间/队列 3 秒、对局 2 秒），隐藏页面降频到约 15 秒且不判离线。
- **多人对局**：`game_match` 仍是唯一对局行，新增 `game_match_player` 参与者表；访问闸口从“仅 owner”扩展为“owner 或参与者”，视图恒按请求者席位投影。AI 补位、掉线代管与回合超时代走一律只用本地规则策略（`chooseLocal`），由可见页面的 `ai-turns` 同步执行，不创建模型任务、不计费；服务端不在后台自动推进任何回合。
- **裁决**：2 名真人一方离线 120 秒或主动退出即判负（双方同时掉线判中止不计分）；≥3 人局离开转系统代管、回来即接管；同一席位累计 3 次回合超时视同离开；全员离线 10 分钟作废；超时只代走、不判负。旧存档没有 `arena` 字段，永不自动超时。
- **天梯积分**：成对 Elo `elo-pair-k32-v1`（K=32、S=400、新号 1200、下限 100、整数零和）；仅“至少 2 名真人且存在跨阵营真人对手”的联机局计分，同阵营真人不互相转分，AI 不入列；上榜门槛 5 场计分局，同一对手每日最多 5 场计分局（逐对跳过，可配置为 0 不限）。
- **历史与会话**：`GET /game/history` 服务端分页并按游戏/状态/结果/模式/关键词筛选，`GET /game/history/stats` 区分人机与联机桶；`GET /game/sessions` 返回全部进行中对局供“继续对局”。在场信息存 Redis、可续期只看数据库 `update_time`（单人 14 天、多人 24 小时、全员离线 10 分钟），Redis 丢失按“全部在线”处理，绝不误判代管或判负。

### 好友与房间邀请（2026-12-15）

- **入口与权限**：`/game/friends`（好友页，菜单 `path=friends`，权限复用 `game:plaza:list`；写操作复用 `game:match:play`，不新增权限字符/配置键/操作日志）。侧边栏「好友」与大厅顶部「好友」入口共享红点角标（待处理收到的好友申请 + 有效房间邀请；30 秒静默轮询，写操作后立即刷新，0 隐藏、>99 显示 `99+`）。
- **好友关系（申请—同意）**：按昵称模糊或纯数字 `user_id` 精确搜索启用账号（排除自己；结果仅昵称/头像/`userId`/关系四态，最多 20 条并提示截断；用 `ESCAPE '!'` 按字面匹配通配符）；同向重复申请幂等、反向并行申请后到者 409 提示在申请列表处理；同意后事务内成对写入双向关系并清理申请；支持拒绝、撤回、删除好友（二次确认；双向删关系并清理双方待处理申请与互发邀请，不影响当前房间与在途对局）；上限 200 好友 / 各 100 待处理申请与邀请。
- **房间邀请（通知—同意入房）**：房主与房间成员在房间页「邀请好友」向好友发邀请（同一房间同一被邀请人仅一条待处理；被邀请人忙碌允许发送并提示占用）；被邀请人同意后复用 `RoomService.joinLocked` 加入（座位分配、新成员加入重置准备、一人一联机上下文与满员/开局校验）；占用 409 保留邀请，房间已满/已开局/解散/非好友则关闭邀请并返回中文原因；仅邀请人或房主可撤回。
- **活动状态**：无全局在线心跳，仅展示 `IDLE` 空闲 / `IN_ROOM` 房间中 / `IN_QUEUE` 匹配中 / `IN_MATCH` 对局中（由现有房间成员/匹配队列/联机对局表按 `LobbySettings` 阈值批量推断）；不显示房间号、对手或登录信息。
- **数据与锁**：3 张表 `game_friend`（双向各一行）/ `game_friend_request` / `game_room_invite` 仅存待处理、终态即删、无 `status` 列、无外键、不参与清理；写操作统一锁序 `sys_user(user_id 升序) → game_room → 关系/申请/邀请行`；`upgrade_friends.sql` 幂等并附回滚注释。
- **已知限制**：`friends` 读端点仅要求 `game:plaza:list`（标准 `game_player` 同时具备 play 权限；若自定义角色只有 `game:match:play`，房间内打开好友邀请选择器会 403）；好友搜索覆盖全部启用账号（含未开通游戏权限/管理员账号，可按产品口径收紧）；无黑名单/聊天/实时推送；失效邀请/申请以读过滤 + 邀请时惰性清理（`deleteStaleInvites`）。
- **已知限制**：狼人杀多人暂不开放（夜间 `state.turn` 会泄露角色持有者，待修 US-18）；没有回合超时判负、观战视角切换、房间踢人/聊天/密码/改设置、赛季与积分衰减；无 `game_player` 的邀请者访问邀请链接仍是 404；同一出口 IP 多账号联机可能撞分层限流；6 位房间号可枚举（加入失败由限流兜底）；回放与 `hostedSteps` 只统计最近 100 步；多人大富翁只在存活席位 ≤1 时终局，全部真人破产但仍有多个 AI 存活时不会额外提前结算。

### 游戏空间视觉与对局回放（2026-12-16）

- **界面语言**：游戏空间（广场、详情、对局、文字冒险、智能体、对局记录、联机大厅、房间、好友、排行榜）统一圆角标尺（小控件 6px、面板/按钮 8px、棋盘外框/弹窗/横幅 14px、标签胶囊 999px）与几何美学；席位使用分层 SVG 鲸鱼娘虚拟形象（设置中可开关、调整大小）；棋盘支持木纹经典/青石冷玉/夜空星局三套材质与背景透明度调节，并提供减少动画与调试模式开关。
- **几何背景**：`qiluo-ui/src/components/game/GeoScape.vue` 以确定性 SVG 输出广场横幅与各游戏专属抽象几何构图（同心圆弧、斜切色带、菱形、移动轨迹、点阵、星盘、罗盘、月牙山形等），替代旧等距村落场景。每款游戏按场景语义色叠加盘面色调：五子棋暖木琥珀、象棋宣纸朱砂、围棋素纸墨色、中国跳棋青蓝、国际跳棋青蓝米白、飞行棋晴空航线、斗地主暖红牌桌、大富翁海湾青绿、狼人杀夜蓝月色、文字冒险晨雾金蓝；三套棋盘材质仍自动联动。
- **各游戏棋盘**：五子棋角部扇形、虚线内框与星位光环；中国象棋河界徽记、菱形点缀与四角回纹折角；围棋同心星轨盘面与几何棋子罐；中国跳棋双方阵地凸包着色、星盘辐条与同心环；国际跳棋主题自适应棋子与王冠；飞行棋虚线机场框、圆角航格、双环起点与圆形终点；斗地主几何牌桌与扇形牌背；大富翁中央蓝图网格与同心圆环。
- **历史对局回放**：回放弹窗支持自动播放与手动暂停——独立的「暂停」按钮（仅播放中可用），播放按钮按状态显示「自动播放 / 播放中 / 继续播放 / 重新播放」，状态栏显示「待播放 / 播放中 / 已暂停 / 已到结尾」；空格键可切换播放/暂停，拖动进度条、点击时间线或上一步/下一步都会立即暂停自动播放。

## 分支与贡献

- **`main`**：开源稳定分支，只保留可公开的框架本体，**不得包含任何真实密钥、默认密码、个人凭证或内部资料**；仅在 `dev` 验证通过并由维护者确认后才合入与推送远程。
- **`dev`**：开发主分支，所有日常开发与功能整合以此为准；功能/修复工作分支（如 `feat/*`、`fix/*`）从 `dev` 切出，完成后合回 `dev`。
- **凭证约束**：`application.yml` 中数据库密码与 JWT 密钥只以环境变量占位符出现（`QILUO_DB_PASSWORD`、`QILUO_TOKEN_SECRET` 等，不设默认值）；`.env.local`、`application-local.yml`、证书私钥、真实模型凭证与内部协作/参考目录均已忽略，不得入库。
- **发布流程**：工作分支 → `dev` 集成验证（后端 `mvn package`、前端 `npm run test && npm run build`）→ 维护者确认 `dev` 无误后合并到 `main` → 推送远程。首次推送前确认远程为全新空仓库，避免旧的本地历史被带入。

### 文字冒险：万象故事

- **入口**：`/game/adventure/create` 工坊与 `/game/adventure/play/:id` 阅读器，均为隐藏动态路由；读取、开局、行动、放弃沿用 `game:match:query|play`。
- **剧本**：内置《雾港来信》《星港回声》《青岚行记》《拾光森林》四套原创三章故事，也可填写私人世界名称、题材、主角、世界观与排除项。
- **玩法**：章节正文、目标、3–4 个行动选项和最多 300 字自由行动；服务端先解释意图并裁决资源/线索/进度，再生成与审核正文。模型不能直接改物品、生命或胜负。
- **费用与恢复**：生成与独立审核共享每日额度、RPM 与并发上限；阅读、刷新、背包和回放不调用模型。任务有 50 秒租约，迟到或放弃后的回答不会推进剧情，恢复不重复收费。
- **边界**：`CUSTOM` 必须启用可用文本模型，内置剧本可关闭模型走内建文本；正文按 seq 分页存于 `game_adventure_content`，不把历史全文塞进每个快照。内容审核与来源标识已在代码层预留，但公开上线仍需另行完成出版审批、实名防沉迷、生成式 AI 备案/安全评估与生成内容标识，不能把“18+”或私人剧本当作豁免。

### 大富翁：海湾大亨

- **经典经济**：2–4人（1位真人+1–3位AI）、40格、28张地契、8个地产组，每人1500游戏币；经过出发港领取200，最后存活玩家获胜。
- **完整经营链路**：购买、轮流竞拍、均匀建拆、酒店、有限建筑库存、多资产/现金/出狱卡交易、抵押解押、监狱、机会/社区卡、债务救援、破产继承与银行拍卖。
- **数字版规则**：所得税固定200、奢侈税100、停车无奖励池、自动收租；玩家在管理窗口顺序经营，竞拍退出后本场不可重入。原回合归属与当前决策席位分开，拍卖与交易可自然交接给人类。
- **资金精度**：接口金额为百分之一游戏币的整数，例如750表示7.50；抵押转入费用与后续解押利息分别结算。游戏币不关联充值、提现或真实资产。
- **视觉交互**：原创SVG轻3D海湾建筑、棋子和骰子，支持地图/当前路线/地契列表、资产簿、交易编辑、竞拍、救援、后果确认及深浅主题。客户端不生成权威骰子或胜负。
- **AI与存档**：文本模型、决策模型及混合模式沿用现有网关；无模型或模型失败时本地策略接管。每次确认动作保存版本和快照；人类破产后暂停新AI任务，选择继续观战才恢复，付费模型仍消耗个人额度。
- **实现边界**：规则版本为 `monopoly-qiluo-classic-v1`；当前回放一次加载完整快照，尚未做长局分页优化。模型连通、完整浏览器对局与长局性能需另行验收，不能把编译成功当作这些行为已验证。

核心实现位于 `qiluo-system/.../game/engine/Monopoly*.java`，前端位于 `qiluo-ui/src/components/game/Monopoly*`，接口字段与动作白名单见 `sql/game-openapi.yaml`、`GameContracts.java` 和前端 `src/types/game.ts`。

### 本地模拟与编译

在 `qiluo-ui` 下执行 `npm run dev:mock` 可启动不连接后端、数据库或真实模型的模拟环境；账号 `mock-player` / `mock-admin`，演示密码 `mock123`。mock模式显式固定 `/dev-api` 前缀，生产构建禁止使用mock模式。

大富翁专用模拟场景包括 `monopoly-buy`、`monopoly-auction`、`monopoly-trade`、`monopoly-debt`、`monopoly-jail`、`monopoly-build`、`monopoly-transfer`。响应均标记 `simulated: true`；**模拟卡组与建房申请是界面开发用的简化版本，不替代Java权威规则，也不证明真实模型联通。**

仅编译，不运行测试：

```bash
# 后端，在 qiluo 目录
mvn -DskipTests compile

# 前端，在 qiluo-ui 目录；含类型检查与生产打包
npm run build
```

需要另行验证时可执行后端 `mvn test`、前端 `npm run test`。2026-10-29 本轮最终后端编译、前端生产构建通过；按用户要求停止后续交互测试，完整浏览器玩法验收未完成。Vite仍报告原有大依赖分块以及未来native配置加载方式的提示，不影响此次构建成功。

## 默认账号

| 账号 | 密码 | 说明 |
| --- | --- | --- |
| admin | admin123 | 超级管理员 |

## 对象存储与文件上传

- 存储配置预置于 `sys_oss_config` 表的 4 行记录：`local`（默认，免配置，本地磁盘模式）、`aliyun`、`tencent`、`minio`
- `local` 模式开箱即用：文件落盘目录取 `application.yml` 中的 `qiluo.profile`（如 `D:/qiluo/uploadPath`），经 `/profile/upload/**` 静态映射访问
- 使用云存储 / MinIO：在【系统管理 → 存储配置】中填写 `endpoint`、`access_key`、`secret_key`、`bucketName`，再将该配置设为默认即可；配置列表中 `secret_key` 回显脱敏（`******`），编辑时保持掩码不会覆盖真实密钥
- 文件信息表 `sys_file` 只保存相对 key 与文件类型等元数据，不落完整 URL；访问地址按"当前默认存储"动态签发——云存储为预签名 URL（有时效），本地存储为 `/profile/upload/` 静态路径
- 生产环境建议通过环境变量等安全方式注入 `access_key` / `secret_key`，避免明文密钥入库与入库后泄露

## 验证码

登录页使用 tianai-captcha（1.5.2）滑块验证码，后端接口 `GET /captcha/generate` 与 `POST /captcha/check`：

- 背景图位于 `qiluo-admin/src/main/resources/captcha/bg`（bg1 ~ bg6.jpg），由 `CaptchaResourceConfiguration` 注册进资源库；滑块模板/字体使用 tianai 内置默认资源
- 前端为自绘滑块组件 `qiluo-ui/src/utils/captcha/SliderCaptcha.vue`（按 tianai 1.5.2 契约实现，背景/滑块图以 base64 返回）

## 扩展指引：部门 / 岗位回填

`sys_user.dept_id` 字段已预留（可空、含 `idx_dept_id` 索引），前后端均不做强依赖。如需恢复部门/岗位能力，可参考同类管理框架的 dept / post 设计，按 qiluo 的模块边界加回：

1. 后端在 `qiluo-system` 补充 dept/post 的 domain、mapper、service（如需补建 `sys_dept` / `sys_post` 表），在 `qiluo-admin` 加对应 Controller
2. 前端在 `qiluo-ui` 增加页面与 `src/api/system.ts` 接口封装
3. 追加菜单与权限字符的 `sys_menu` SQL（权限字符命名沿用 `system:dept:*` 风格即可）

## 相对参考框架的差异清单

**已移除：**

- 代码生成（gen 模块与 `gen_*` 表）
- 定时任务（quartz 模块与 `sys_job` 表）
- 部门 / 岗位（dept / post 模块与 `sys_dept`、`sys_post` 表；`sys_user.dept_id` 仅预留字段）
- 数据权限（`@DataScope` 注解、data_scope 过滤与部门树关联列）
- 多数据源（Druid / dynamic-datasource，改用 Spring Boot 默认 HikariCP 单数据源）
- 服务器监控（Server / oshi；监控菜单仅保留缓存监控 `monitor/cache` 与在线用户 `monitor/online`）
- AI 对话（qiluo-ai 模块与 `ai_model_config` / `ai_chat_session` / `ai_chat_message` 三表，含 SSE 流式对话链路）

**已回补 / 新增：**

- 通知公告：`/system/notice` CRUD（Markdown 内容）+ 首页公告展示与已读跟踪（`sys_notice_read` 表，`/dashboard/notices*` 登录即可访问）
- 数据大屏：ECharts 可视化页面（`GET /dashboard/screen`）
- 数据清理：`CleanupHandler` SPI 扩展点 + 每日 04:00 定时清理（保留天数存 `sys_config`，键 `sys.cleanup.<key>`）
- 多主题配色：谷歌风/极简/极客/小清新四预设 + 自定义主色派生，纯前端持久化（localStorage）

**配置开关控制（默认关闭）：**

- 开放注册：`POST /register` 匿名接口 + 登录页注册入口，由参数 `sys.account.registerEnabled`（true/false）控制；注册仅插 `sys_user` 单表不挂角色，角色由管理员后续分配
- 站点名称 / 浏览器标题：参数 `sys.site.name`、`sys.site.title`，经匿名接口 `GET /site/config` 下发，登录页 / 侧边栏 / 标签页标题动态渲染

**保留：**

- POI 4.1.2：`@Excel` 注解 + `ExcelUtil` 的 Excel 导入导出能力完整保留，用户/角色/日志等列表页仍可导出
- 文件按钮级权限：文件查询/上传/下载/删除（`system:file:query|upload|download|remove`），通用端点 `/common/upload|download` 同样纳入 `system:file:*` 权限控制
