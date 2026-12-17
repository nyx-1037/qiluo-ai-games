# AGENTS.md — 七洛AI游戏（qiluo）

> 版本 4.2.0 · 2026-12-15 好友系统增补版（基线 4.1.0 · 2026-12-13 源码核对）。项目已从“轻量管理系统”扩展为“轻量管理系统 + AI 游戏子系统”，本文约束对两者同时生效。

## 开发原则

遵循最小改动、不做超出需求的事、明确假设、可验证的成功标准。修改代码前先阅读相关模块与 `wiki.md` 对应章节，改动后通过实际命令验证。

## 项目定位

七洛（qiluo）当前包含两条并列主线：

1. **轻量管理系统**：RBAC、动态菜单路由、操作/登录日志、字典/参数、通知公告与已读跟踪、文件上传与对象存储、分层限流、数据清理、数据大屏、多主题配色、开放注册。
2. **AI 游戏子系统**：五子棋 / 斗地主 / 飞行棋 / 大富翁 / 中国象棋 / 围棋 / 跳棋 / 狼人杀八款纯规则引擎 + 文字冒险叙事子系统 + 个人智能体 + 局内 AI 托管（代打人类席位）+ 受控模型网关（文本模型 OpenAI-Compatible、决策模型 System One）+ 每用户额度账本 + AI 调用监控 + 全程可回放对局 + 联机大厅（房间/匹配）+ 按游戏分榜的天梯/人机排行榜 + 可筛选对局历史 + 在线会话与跨设备续局 + 好友与房间邀请（好友申请—同意、玩家搜索、房间邀请与红点摘要）。

文字冒险不是第九个 `GameEngine`：它使用独立 `AdventureService`、非席位叙事任务和正文分块存储，只共享身份、CAS、额度与受控模型基础设施。中国象棋的规则版本为 `xiangqi-qiluo-classic-v1`；狼人杀首版**不开放联机**（夜间公共投影泄露角色持有者，见“已知限制”）。联机复用 `game_match` 单行（`payload.arena=MULTI`）+ 参与者表 `game_match_player`，不新建对局表；房间与匹配队列是独立表，排行榜只读汇总表，历史/统计从 `game_match`/`game_rating_log` 读摘要。好友系统是独立增量：输入契约复用 `LobbyContracts`（`FriendTarget` 与 `FriendRelation`/`FriendPresence` 枚举），3 张好友表（`game_friend`/`game_friend_request`/`game_room_invite`）只存待处理、终态即删、无 `status` 列，不参与清理，不新增权限字符与 `sys_config` 键。

**仍刻意移除、不要回填**：代码生成、quartz 定时任务、部门/岗位、数据权限 `@DataScope`、多数据源、服务器监控（仅保留缓存监控与在线用户）、旧 AI 对话（原 `qiluo-ai` 模块与 `ai_*` 三表、SSE 流式对话）。AI 游戏不是旧 AI 对话的复活：它不提供通用聊天、不接收自定义提示词、不启用流式请求。

统一接口协议（AjaxResult / TableDataInfo / RouterVo）保持不变，但**不要按参考框架的习惯把删掉的能力加回来**。

## 仓库布局

- `qiluo/` — 项目本体（Maven 多模块后端 + Vue 3 前端）；数据库初始化脚本位于 `qiluo/sql/qiluo.sql`，游戏接口契约位于 `qiluo/sql/game-openapi.yaml`。
- `wiki.md` — 项目知识库（基于源码核对，含 `路径:行号` 引用），**深入改动认证/动态路由/数据库/AI 游戏前先读对应章节**。
- `AGENTS.md` — 本开发规则文档。

## 常用命令

后端（在 `qiluo/` 下，无 Maven wrapper，JDK 17）：

```bash
mvn package                 # 编译 + 运行全部测试 + JaCoCo，产物 qiluo-admin/target/qiluo-admin.jar
mvn test                    # 只跑后端测试（JUnit 5 + Mockito；测试类与用例数量以实际输出为准）
mvn -pl qiluo-system -am test   # 只跑某模块及其依赖的测试
mvn -DskipTests package     # 仅打包、跳过测试
```

**启动前必须提供环境变量**（`application.yml` 未给默认值，缺失会启动失败）：

```bash
export QILUO_DB_PASSWORD=...
export QILUO_TOKEN_SECRET=...        # HS512 密钥，长度足够
# 常用可选：QILUO_DB_URL / QILUO_DB_USER / QILUO_REDIS_HOST / QILUO_REDIS_PORT / QILUO_REDIS_PASSWORD
# 本地文件根目录：QILUO_PROFILE（默认取 application.yml 中的 qiluo.profile）
# 游戏模型出站：QILUO_GAME_ALLOWED_ORIGINS / QILUO_GAME_PRIVATE_ORIGINS
# 游戏凭证：QILUO_GAME_MASTER_KEY（AES-GCM 主密钥，Base64 32 字节）；模型凭证变量名必须以 QILUO_GAME_MODEL_ 开头
```

前端（在 `qiluo/qiluo-ui/` 下，Node `^22.18.0 || >=24.12.0`）：

```bash
npm run dev          # http://localhost:5173，/dev-api 代理到 localhost:8080 并去前缀
npm run dev:mock     # http://127.0.0.1:5173，Vite 插件截断 /dev-api，本地模拟全部游戏接口，不连后端/模型
npm run test         # Vitest：src/views/game/__tests__ + tests/mock*.spec.ts（文件数与用例数以实际输出为准）
npm run type-check   # vue-tsc --build
npm run build        # 先 type-check 再 vite build
```

`npm run test:e2e` 目前只是 `playwright test` 脚本，仓库没有 Playwright 配置与 E2E 用例，**不要把它当作质量门禁**；真实测试全部走 Vitest。

数据库（MySQL 5.7/8.0）：

```bash
mysql -uroot -p qiluo_ai_games_db < qiluo/sql/qiluo.sql  # 唯一 SQL：33 张表（15 sys_* + 18 game_*）+ 全部游戏菜单 / game_player 授权 / 12 个游戏配置键
```

`qiluo.sql` 是唯一的数据库脚本（33 表 / 全部 `game_*` / 菜单 / `game_player` 授权 / 12 个游戏配置键；已合并原四个增量升级脚本的全部结构与数据），含 `DROP TABLE`，**仅用于全新空库安装，严禁在已有库重跑**。`sql/game-openapi.yaml` 是游戏接口契约文档，不执行。SQL 只以静态文件交付，未经用户逐次明确授权不得执行到本地数据库。

数据表共 **33 张**（`sys_*` 15 + `game_*` 18）。联机/统计 7 张：`game_room`、`game_room_member`、`game_match_queue`、`game_match_player`、`game_player_stats`、`game_rating_log`、`game_rating_pair_daily`；好友 3 张：`game_friend`（双向各一行，PK `(user_id,friend_id)`）、`game_friend_request`（仅待处理，PK `(from_user_id,to_user_id)`）、`game_room_invite`（仅待处理，`UNIQUE(room_id,to_user_id)`）——三表**只存待处理/关系、无 `status` 列、终态即删、无外键、不参与清理**。`game_room*`、`game_rating_log`、`game_rating_pair_daily` 与 `game_ai_usage_daily` 是**账本/在线状态**，刻意不参与清理；清理顺序固定为 `game_adventure_content` → `game_match_player` → `game_move` → `game_ai_job` → `game_match`。

默认管理员账号只有 `admin`（超级管理员，初始密码见 README 与 `qiluo.sql` 初始化数据，首次登录后请立即修改）；普通角色 `common` 存在，`game_player` 角色由 `qiluo.sql` 创建但不自动分配给任何用户（游戏空间菜单与好友菜单只授给 `game_player` 角色，不自动分配角色）。

## 凭证与提交约定

- 不得在仓库中提交真实密钥、个人凭证或本地环境文件；`application.yml` 的数据库密码与 JWT 密钥只能是环境变量占位符 `QILUO_DB_PASSWORD`、`QILUO_TOKEN_SECRET`（无默认值，缺失启动失败）。
- `.env.local`、`application-local.yml`、证书私钥、真实模型凭证等本地文件不得入库。
- 提交前检查 `git status` 与 `git diff --cached`；不要把内部资料、构建产物、密钥或缓存文件加入暂存区。

## 模块边界（后端，包名 `com.qiluo`，禁止 Lombok）

依赖方向：`admin → framework → system → common`，不可反向。

| 模块 | 只放什么 |
| --- | --- |
| `qiluo-common` | 常量、异常、注解、工具、统一响应/分页、Excel、XSS 过滤、CleanupHandler SPI；`common.game` 仅放游戏契约/API 接口/模型 SPI（`GameContracts`、`AdventureContracts`、`LobbyContracts`、`GameService`、`AdventureService`、`LobbyService`、`FriendService`、`LeaderboardService`、`MultiplayerMatchService`、`GameModelService`、`ModelGateway`、`GameModelProtocol`、`AdventureModelProtocol`、`ModelSecurity`、`GameException`），不得依赖 Spring Web 业务实现 |
| `qiluo-framework` | Spring Security + JWT、注册服务、多形态验证码、AOP 日志/限流、分层限流过滤器、对象存储客户端、Redis 配置；`framework.game` 放模型网关与出站安全（`GameModelGateway`、`GameModelSecurity`、`SafeModelHttp`、`LangChainTextClient`、`SystemOneClient`、生成冒险用的受控文本客户端、`GameAiConfiguration`） |
| `qiluo-system` | domain + mapper（接口）+ service（含数据清理编排）；`system.game` 放纯规则引擎（`engine/`，含 `XiangqiEngine`）、持久化行对象（`domain/GameRows`、`domain/FriendRows`）、编排服务（`GameServiceImpl`、`MatchStore`、`AiJobService`、`AiBillingService`、`AiDecisionService`、`GameModelServiceImpl`）与 `GameMapper`；`game.lobby` 放房间/匹配/排行/历史/会话/结算/好友（`RoomService`、`MatchmakingService`、`MatchSettlement`、`RatingCalculator`、`LeaderboardServiceImpl`、`HistoryService`、`LobbySessionService`、`MultiplayerGames`、`MatchExpiryService`、`LobbySweeper`、`FriendServiceImpl`）与 `LobbyMapper`/`MatchPlayerMapper`/`FriendMapper`（XML 在 `qiluo-system/src/main/resources/mapper/game/FriendMapper.xml`）；`game.adventure` 放剧本、内建叙事裁决与模型输出校验；`AdventureServiceImpl`/`AdventureStore`/`AdventureJobService` 独立编排叙事，不复用 `GameEngine` |
| `qiluo-admin` | 启动类 `QiluoApplication`（`@EnableScheduling`）、**所有 Controller**、`application.yml`、`logback-spring.xml`、验证码背景图；`web.controller.system.game` 放游戏入口（含 `GameLobbyController`/`GameSocialController`/`GameFriendController`），`web.game.infrastructure.GameWebConfiguration` 放游戏专用严格 JSON 解析器与 `/game/**` no-store 拦截器 |

分层规则：Controller 只写在 `qiluo-admin` 的 `com.qiluo.web.controller.{system,monitor,common}`（游戏在 `system.game` 子包）；业务实体/持久化只在 `qiluo-system`。新接口返回 `AjaxResult` / `TableDataInfo`（PageHelper 分页，`startPage()` + `getDataTable(list)` 模式）。游戏接口例外：统一用 `AjaxResult`，但严格错误码与异步响应由 `GameExceptionAdvice` 局部处理。

## AI 游戏子系统硬约束（改动前必读）

**数据与身份**

- 身份只来自认证上下文（`SecurityUtils.getUserId()`）；玩家提交的智能体/对局/动作中不得携带可信 `userId`，服务端所有查询都按 owner 或参与者过滤。
- `GameContracts` 是前后端定稿契约；新增字段必须同步 `qiluo-ui/src/types/game.ts`、`sql/game-openapi.yaml` 与严格解析器。客户端只能提交“意图”（落子、叫分、出牌、掷骰、移动），**骰子点数、随机种子、胜负、席位、手牌均以服务端状态为准**。`LobbyContracts` 是联机/排行/历史/会话/好友的输入契约，`LobbyService`/`LeaderboardService`/`MultiplayerMatchService`/`FriendService` 是输出契约，改字段必须同时改这几处与 openapi。
- `GameWebConfiguration` 只对 `GameContracts`、`AdventureContracts`、`LobbyContracts` 的直接嵌套 DTO 启用严格 Jackson：拒绝未知字段、重复字段、尾随 JSON、字符串转数字/布尔、浮点转整数、空串强转。**不要把该严格配置推广到系统其他接口，也不要为 `LobbyContracts` 放宽 `GameContracts`**。
- 引擎输出必须经 `GameEngine.view(state, seat)` 白名单投影；完整 `payload`（含种子/私有字段）只存库，不得直接返回客户端。玩家视角永远看不到其他席位手牌与随机源。多人局必须按**请求者席位**投影（`MatchStore.view(row, seat, job)`），不得把 owner 席位当作所有参与者视角。
- `game_match.version` 是乐观锁；`commandId` 是幂等键；棋类写对局必须走 `MatchStore.save` 的 CAS 与 `game_move` 事件表。新增棋类动作不得绕过 `MatchStore.apply`；终局必须经 `MatchSettlement.apply/end` 单一入口（同事务写参与者结果、统计与积分流水）。**文字冒险例外，必须走 `AdventureStore`**，不得传入 `GameEngines`/`MatchStore.apply`。

**多人联机、房间与匹配（MULTI）**

- 对局仍是单行 `game_match`；参与者写 `game_match_player(match_id,user_id,seat,outcome,end_reason,rated,rating_delta,left_early)`，`game_match.user_id` 保持为“开局房主/单人玩家”。访问闸口 `MatchStore.gate` 接受 owner **或**参与者并返回请求者席位，非参与者一律 404（不泄露对局是否存在）。
- 房间落库 `game_room`/`game_room_member`，队列落库 `game_match_queue`；数据库是真相源，Redis 只存在场（`GAME_PRESENCE_KEY`）与房间墓碑（`GAME_ROOM_TOMBSTONE_KEY`）。**一人同时只能处在一个联机上下文**（房间、队列、进行中的多人对局互斥），由 `UNIQUE(user_id)` 兜底；单人局不受影响。
- 房间：6 位房间号（字符串保留前导 0，`UNIQUE(code)`）、公开/私有、准备=参加下一局、房主恒视为已准备；开局**只带入在场且已准备的成员**，只有新成员加入才重置准备；房主离线 90 秒转移给最早加入的在场成员，无人在场则解散。匹配房由服务端创建并进入 10 秒自动开局倒计时，倒计时结束时若有成员在后台或离线则取消、退回等待房。
- 匹配：池键 `(game_type, variant, players)`，即到即配 + 积分最近优先（锚点=入队最早者，候选按积分差/入队时间/user_id 升序）；后台排队者不参与配对但保留在队列；队列心跳超时（默认 90 秒）出队。配对与取消并发以服务端先后为准。
- **多人局的 AI 补位、掉线代管、回合超时代走一律只用 `GameEngine.chooseLocal` 本地策略**，由可见页面请求 `ai-turns` 在行锁内同步执行：不创建 AI 任务、不调用模型、不占额度、`job` 恒为 null。多人局必须拒绝 `autopilot` 与回合设置（409）。服务端**不得在后台自动推进任何回合**。2 秒轮询仍是唯一驱动。
- 掉线裁决（行锁内惰性）：恰好 2 名真人时一方离线超过 `sys.game.match.offlineSeconds`（默认 120 秒）或主动退出即判负，留守方判胜；**双方同时离线超过阈值判中止且不计分**；≥3 名真人时离开/超时转系统代管（`payload.systemSeats`），回到对局即自动恢复手动控制；同一席位累计 3 次回合超时视同离开；全员离线超过 `allOfflineMinutes`（默认 10 分钟）作废。**没有“回合超时判负”，只有代走**。
- 过期：旧存档没有 `payload.arena` 一律视为 SOLO 且**永不自动超时**；单人/1 人 AI 补位练习房按 `soloIdleDays`（默认 14 天），多人按 `idleHours`（默认 24 小时）；过期收尾惰性触发 + 5 分钟巡检兜底，恢复不重新收费。
- 多人能力元数据在 `MultiplayerGames` 静态注册表（人数、变体、`turnSeconds` 覆盖、`available`、`rated`、`ranked`），不建元数据表。**狼人杀 `available=false`、原因“联机修复中”**：夜间 `state.turn` 会泄露角色持有者（US-18），修复前不得开放建房/匹配；排行榜仍保留其人机榜页签。文字冒险 `ranked=false`、不设榜、不进房间/匹配/会话超时。
- `GameEngine.outcomes(state, seats)` 与 `sides(state, seats)` 是多人结算的扩展点：默认按 `state.winner` 逐席位给 WIN/LOSS/DRAW，阵营共胜与全员破产由引擎覆盖；同阵营真人之间不转移积分。新增棋类若要联机，必须显式实现/覆盖这两个方法并补测试。

**排行榜、历史与在线会话**

- 排行榜按游戏分榜，两个口径并列：`RATED` 天梯榜（积分降序→胜场→场次升序→user_id）与 `AI` 人机榜（对 AI 胜场降序→胜率→场次升序→user_id，标注“娱乐榜”）。只公开昵称与头像，不返回 user_id/登录账号/邮箱/手机；停用/删除账号排除，管理员不特殊排除。
- 天梯规则 `elo-pair-k32-v1`：K=32 恒定、S=400、新号 1200、下限 100；成对 Elo，`j` 只遍历与 `i` **不同阵营的真人**，同阵营真人不转分、AI 不入列；HALF_UP 取整后由 user_id 最大者吸收残差，保证整数零和。**只统计“至少 2 名真人且存在跨阵营真人对手”的联机局**；人机局、1 人练习房、全员离线作废、超时未完成不计分。房间局与匹配局都计分。
- 上榜门槛 `sys.game.rating.minRatedGames`（默认 5 场计分局）；同一对手每日计分局上限 `sys.game.rating.sameOpponentDailyCap`（默认 5，0=不限，计数表 `game_rating_pair_daily`，超限只跳过该对）。配置越界或无法解析一律回落默认值；改库后需删 Redis `sys_config:<键>` 才立即生效。
- 历史 `GET /game/history` 用 `JSON_EXTRACT` 在 SQL 侧取摘要、服务端分页（默认 20、上限 100），行含 `arena/source/outcome/endReason/mySeat/opponents/opponentCount/rated/ratingDelta/ratingAfter/unratedReason/leftEarly/replayable`；`ADVENTURE` 只出现在历史列表，不写统计表。`GET /game/history/stats` 的联机桶从 `game_rating_log` 聚合（账本不清理），单人/人机桶来自 `game_player_stats.ai_*`，两桶不混算；单人/人机局恒写 `SINGLE_HUMAN`，联机局永不写。
- 在线会话：在场（Redis `game:presence:{matchId}`）与可续期（数据库 `game_match.update_time`）**必须分离**。轮询只刷新在场，不续期；只有走子续期。`GET /game/sessions` 返回全部进行中对局摘要（联机优先、轮到我优先），SQL 用阈值过滤已过可续期的对局。Redis 丢失按“全部在线”处理，绝不误判代管或判负。
- `/game/**` 所有响应必须带 `Cache-Control: no-store, no-cache, must-revalidate, max-age=0`（`GameWebConfiguration` 的 `NoSharedCacheInterceptor`），避免共享缓存把 A 的席位视角发给 B。

**好友系统（FRIENDS）**

- 独立增量、不改既有大厅/对局行为：功能为“好友申请—同意、玩家搜索、房间邀请（发送/撤回/接受/拒绝）、红点摘要”。3 张表 `game_friend`（双向各一行，PK `(user_id,friend_id)`）、`game_friend_request`（仅待处理，PK `(from_user_id,to_user_id)`）、`game_room_invite`（PK `id`、`UNIQUE(room_id,to_user_id)`：同房同被邀请人仅一条、不论邀请人）；**行存在即待处理、无 `status` 列、终态即删**（同意/拒绝/撤回/删好友/失效清理即 DELETE），不存历史、无外键、不参与清理；上限 200/100/100、搜索 20/关键词 64 是 `LobbyContracts` 常量，不新增 `sys_config` 键。
- 权限不新增字符：读端点与菜单用 `game:plaza:list`，写端点用 `game:match:play`；不加 `@Log`；`/game/**` 既有 `NoSharedCacheInterceptor` 自动 no-store；身份只取 `SecurityUtils.getUserId()`，非当事人一律 404（不泄露关系/申请/邀请/房间是否存在）。仅持 `game:match:play` 的自定义角色读好友端点会 403（Q-02，按冻结实现；`game_player` 同时拥有两个权限）。
- 契约与严格 JSON：请求体只允许 `LobbyContracts.FriendTarget{@NotNull Long userId}`（不做 `@Min`，≤0 与不存在同为 404）；`FriendRelation`/`FriendPresence` 枚举同在该类；**好友 DTO 必须是 `LobbyContracts` 的直接嵌套类型**才会命中 `GameWebConfiguration` 严格解析（未知字段、重复键、尾随 JSON、字符串数字、浮点、空串与 null 一律 400「请求参数或动作格式不符合契约」）。接口 `common.game.api.FriendService`（12 方法，返回 `ObjectNode`）由 `GameFriendController` 暴露：`/game/friends`、`/game/friends/summary`、`/game/friends/search`、`/game/friends/requests`、`/game/friends/requests/{requesterId}/accept|reject`、`/game/friends/requests/{targetId}`、`/game/friends/{friendId}`、`/game/rooms/{roomId}/invites`、`/game/rooms/{roomId}/invites/{userId}`、`/game/friends/invites/{roomId}/accept|reject`；输出字段与 `qiluo-ui/src/types/lobby.ts`、`sql/game-openapi.yaml` 逐字同步。
- 全局锁序（好友写操作唯一约定）：`sys_user`（按 `user_id` 升序逐行 `FOR UPDATE`、去重，行存在即可、Java 内判 `status='0' AND del_flag='0'`）→ `game_room`（邀请类）→ 写关系/申请/邀请行；无 room→user 反向路径。短事务（`TransactionTemplate`），唯一键冲突由 `DuplicateKeyException` 兜底为幂等。需落库清理的失败（失效邀请、房间已开局/已满、申请对方停用）在事务内删除、**提交后再抛**（返回异常对象 + `unwrap`）——不要改回事务内直接抛（会回滚清理）；占用类 409（已在其他房间/匹配中/联机对局中）直接抛出并**保留邀请**。
- 接受邀请复用 `RoomService.joinLocked`（包内方法，集中已在本房幂等、占用互斥、WAITING、未满、`resetReady`、占座、`touchRoom`、`view`，不含失败计数/`requireJoinAttemptAllowed`）；`join()` 行为与错误判定顺序不变。撤回邀请仅邀请人或房主，其余一律 404「邀请不存在或已失效」；发送邀请仅房间成员（非成员与房间不存在同 404「房间不存在」），只能邀请好友（400），相同 `(roomId, toUserId)` 幂等且不覆盖原邀请人，被邀请人忙碌不拒发、接受时强校验；已在本房间 200 幂等并删邀请；接受成功返回 `RoomView`。
- 有效邀请谓词（`FriendMapper.xml` 的 `validInviteJoin` 片段，列表与计数共用）：`game_room` 存在且 `status='WAITING'` 且成员数 `< players`、邀请人与被邀请人均 `status='0' AND del_flag='0'`、双方仍是好友（`game_friend` 存在）；`invites`/`sentInvites`/`summary.invites`/`inviteCountTo` 同谓词，失效邀请不可见也不计数；无 TTL/巡检，失效申请与邀请只靠读过滤 + accept/reject/删好友/撤回惰性清理（房间删除/开局/解散路径未挂删邀请，孤儿行不显示但仍占 100 上限）。
- 上限与搜索：好友 200 双方校验；待处理申请/邀请 100 以“发出有效数 + 收到有效数”双向校验（失效行不计）；搜索 `LIMIT 21` 判 `truncated`、返回 ≤20 条，关键词 trim 后 1..64 否则 400「请输入昵称或用户ID」/「搜索关键词过长」；`%_!` 按 `ESCAPE '!'` 转义，纯数字 1..19 位精确 `user_id` 优先（溢出只按昵称）；排除自己与停用/删除账号；`relation` 优先级 `FRIEND > OUTGOING > INCOMING > NONE`；只返回 `userId/nickName/avatar/relation`，不含账号/邮箱/手机。`summary`：`incomingRequests`=有效收到申请数、`invites`=有效收到邀请数（**红点 = 两者之和**）、`pending`=我发出的有效待处理申请数（不参与红点，Q-01 口径）。
- `presence` 4 值（`IN_MATCH > IN_QUEUE > IN_ROOM > IDLE`）：由现有表 3 条批量 `IN` 查询推断——`game_match_player JOIN game_match`（`status='PLAYING'` 且 `payload.arena=MULTI` 且 `update_time >= multiFreshSince`）/`game_match_queue.last_seen`（`queueOfflineSeconds`）/`game_room_member JOIN game_room`（`WAITING`/`COUNTDOWN` 且 `last_seen >= roomFreshSince`）；阈值来自 `LobbySettings`（`multiIdleHours=0` 用 1970 起点）。**不新增心跳表、不写 Redis、不推进对局；不代表是否登录，文档与 UI 不写“在线”**；SOLO 对局在朋友视角为 `IDLE`，旧存档无 `arena` 不判 `IN_MATCH`。
- 删除好友在事务内双删关系行、双向待处理申请与双方互发房间邀请；不踢房、不中止在途对局；非好友幂等 200。房间/对局路径不反向依赖好友表，好友表由 `qiluo.sql` 统一初始化。
- 部署与菜单：`qiluo.sql` 创建 3 张好友表 + 「好友」菜单（`path=friends`、`component=game/friends/index`、`route_name=GameFriends`、`perms=game:plaza:list`、`icon=peoples`、`order_num=11`）+ `game_player` 授权（父级用内联派生表反查，不写死 ID）。如需回滚好友功能，按逆序删授权 → 删菜单 → `DROP TABLE IF EXISTS game_room_invite, game_friend_request, game_friend`，不动其他 `game_*` 数据。

**中国象棋（XIANGQI）**

- 唯一规则版本 `xiangqi-qiluo-classic-v1`；10×9 棋盘、32 子、红先、马腿象眼、九宫河界、炮架、将帅照面与自陷将军禁令全部由服务端裁决。
- 动作只有 `XIANGQI_MOVE(fromRow,fromCol,toRow,toCol)` 与 `XIANGQI_RESIGN`；认输不得进入 AI 候选，客户端不得提交胜负或棋谱。
- 将死与困毙都判负；单方长将判负，双方长将及其余三次重复局面按明确规定判和（`REPETITION_DRAW`），每方 60 着无吃子触发自然限着。**当前没有实现赛事规则中的捉/兑/献/闲细分裁判，不要声称赛事认证**；修改规则必须同步引擎测试与目录说明。
- AI 候选来自完整合法着法并按战术排序；模型只能选候选，超时/额度不足回落本地搜索。

**文字冒险（ADVENTURE）**

- 权限沿用 `game:plaza:list`（剧本目录）、`game:match:play`（开局/行动/放弃）、`game:match:query`（读取/正文）；接口前缀 `/game/adventures`，不加 `@Log`。`AdventureContracts` 受 `GameWebConfiguration` 严格 JSON 约束，但不得放宽 `GameContracts`。
- 冒险不是敌方席位：不得伪造 GM 玩家、不得走 `requestAi`、不得让 `ADVENTURE` 进入 `GameEngines`。共享 `game_match` 的归属与 CAS，`game_move` 只存有界事件；正文写入 `game_adventure_content` 并按 seq 分页读取。
- 叙事任务使用 `game_ai_job.kind='NARRATIVE'`、`seat=NULL`、`request_key='OPEN:<commandId>'` 或 `'ACT:<commandId>'`；保留 `uk_job_turn` 并新增 `(match_id,kind,request_key)` 唯一键。阶段仍只用 QUEUED/ANALYZING/DECIDING/COMPLETED/FALLBACK/CANCELLED，细阶段写 `payload.step`。
- 一个冒险同时最多一个推进任务；锁内先查幂等再预留；50 秒总期限、无重试、无流式、事务外请求；迟到/放弃后不得落地，恢复只完成一个安全步骤、不重新付费。等待玩家澄清时结束任务，不长期占租约。
- 四套内置剧本（`HARBOR`/`SPACE`/`MOUNTAIN`/`FOREST`）必须有可完成的三章路径与多结局；`CUSTOM` 必须启用可用 TEXT 模型，无模型时明确失败，不伪装已生成。
- 客户端只提交 `choiceId` 或 ≤300 字行动意图，不能指定资源、胜负或系统提示；服务端先解释意图与裁决，再生成；模型不能直接改奖励/生命/胜负。世界观、行动、模型输入输出都需独立审核，审核异常关闭自由生成；已保存正文不回传隐藏谜底、未揭示地点或随机源。
- 生成/审核调用共享 `game_ai_usage_daily` 与并发上限；除生成与审核外，阅读、刷新、背包和回放不产生模型费用。**产品仍不具备出版审批、实名防沉迷等上线合规能力，不要写成已合规。**

**模型与账单**

- 模型调用只经 `ModelGateway` / `GameModelGateway`：一次调用一次真实请求，`maxRetries(0)`，禁止 SSE/流式、禁止隐式重试、禁止工具调用；单请求总期限 50 秒、响应上限 1MB、连接期 DNS 固定并禁止重定向。
- 出站源站只允许部署级 `game.ai.allowed-origins`；非 HTTPS 还需 `game.ai.private-origins`。`GameModelSecurity` 对回环/私网仅在 `private-origins` 显式授权时放行，链路本地、组播、云元数据（含 AWS IPv6/NAT64/6to4/Teredo）等地址始终拒绝。**管理页面不能修改白名单**。
- 凭证只允许两种形式：`env:QILUO_GAME_MODEL_*` 环境变量引用，或 `AES-GCM` 密文（主密钥 `QILUO_GAME_MASTER_KEY`，AAD `qiluo-game-v1`）。禁止明文入库、禁止回显、禁止写入日志；管理员接口回显掩码是 `********`（与 OSS 的 `******` 不同）。
- 模型管理接口（`/system/gameModel/**`）**不要加 `@Log`**：请求可能含凭证，操作审计由 `game_ai_call` 脱敏计量承担。游戏入口也不要加操作日志。
- 计费以 `game_ai_usage_daily` 为准：先锁用户、再锁日账本、再锁对局/任务；预留 calls/tokens，请求前拒绝则退还，已发送但结果未知按预留保守计量。任何额度基础设施异常都必须关闭付费通道并转本地策略，不能阻断玩法。
- 管理员测试与游戏任务共享并发上限；管理员没有额度豁免。额度配置存 `sys_config` 的 `sys.game.quota`（JSON：dailyCalls/dailyTokens/rpm/concurrency），`game_ai_call` 只存脱敏账单。

**执行与恢复**

- 模型请求不持有数据库事务；短事务由 `GameAiConfiguration.gameTransactionTemplate`（5 秒超时）承担。模型线程池是独立有界执行器 `gameAiExecutor`（默认并发 8、队列 32），拒绝策略为 Abort，拒绝后本地策略接管。
- AI 任务有租约（50 秒）；`AiJobService.recoverExpired` 每 2 秒恢复一个过期任务。迟到答案不得落地：版本/席位/租约不匹配时丢弃并标记 `CANCELLED`，绝不自动开始下一回合或重新收费。
- 模型不可用、无默认模型、额度不足、队列满、答案校验失败都必须回落到 `GameEngine.chooseLocal`；本地策略只能读取当前席位公开视图。
- `AiDecisionService` 只把当前席位视图、最多 12 条历史、最多 64 个候选传给模型；候选先由规则引擎生成，模型返回的 `actionId` 必须命中候选、概率总和为 1（决策模型）、置信度不得低于 `game.ai.confidence-threshold`（默认 -1 不启用），且只能包含 `actionId/summary/probabilities/confidence`。

**AI 托管（AUTOPILOT）**

- 托管只代替玩家操作其人类席位：状态存 `game_match.payload.autopilot={enabled,agent}`（开启时快照整份个人智能体；无新表、无迁移），`POST /game/matches/{id}/autopilot` 复用 `game:match:play`，严格 DTO `Autopilot{expectedVersion,enabled,agentId?}` 不带 `commandId`（同状态重复提交幂等）。
- 开关是版本中性的：只走 `MatchStore.touch` → `touchMatch`，不递增 `version`、不改 `update_time`、不写回放事件，因此不作废在途对手任务；**不要改回 `casMatch`**。
- 托管回合仍由可见页面逐回合请求 `ai-turns`：服务端只在人类回合且 `autopilot.enabled` 时创建任务，任务载荷写 `autopilot=true`，决策主体取快照里的代打智能体而不是 `agentsBySeat`；模型上下文带 `autopilot=true`，固定指令追加托管声明。**服务端不得在后台自动续托管回合**（与“绝不自动开始下一回合”一致）。
- 关闭托管即接管：按 `lockOwner → 日账本 → lockMatch → lockJob` 的锁序，经 `AiJobService.cancelLocked` 把在途托管任务置为 `CANCELLED` 并退还尚未发起的预留；已发出的调用照常结算，迟到答案由 `finish` 的 `!isActive` 守卫丢弃。托管任务在途时更换代打者返回 409。
- `uk_job_turn(match,version,seat)` 决定每回合每席位只有一条任务：被接管取消的托管回合必须由玩家手动完成，同回合再次开启返回 409。**不要为此重开或复用旧行、删除任务或放宽唯一键**。
- 视图只投影 `autopilot{enabled,id?,name,avatar,personality}`（从未开启为 `null`），代打者的模型编号与描述不出服务端；`job` 公开 `seat`、`version`，托管落子 `moves[].hosted=true`。`ADVENTURE` 不支持托管（`boardOnly`）。

**清理与扩展**

- 新增可清理表：实现 `CleanupHandler` + `@Component`，策略键 `sys.cleanup.<key>`（0 停用）。游戏对局/动作/AI 任务、调用记录与冒险正文已接入 `gameMatch`（90 天）与 `gameAiCall`（30 天）；**清理顺序固定为 `game_adventure_content` → `game_match_player` → `game_move` → `game_ai_job` → `game_match`**；`game_ai_usage_daily`、`game_rating_log`、`game_rating_pair_daily`、`game_room*` 是账本/在线状态，刻意不清理。
- 新增棋类：实现 `GameEngine` 并在 `GameEngines` 注册，补 `GameRuleVersions.current`、前端 `GameType`、目录元数据、菜单与测试；若要支持联机，还必须在 `MultiplayerGames` 注册人数/变体/`turnSeconds`，并实现 `outcomes`/`sides`。不要改 `GameServiceImpl` 的通用编排，也不要为联机另建对局表。
- 新增冒险剧本：在 `AdventureScripts` 增加固定 `ScriptId` 与三章安全骨架，补规则可达性测试；**不要新增叙事引擎注册项**，也不要让剧本绕过 `AdventureValidator` 的实体引用、选项可达和奖励范围校验。
- 新增模型协议：实现 `ModelGateway` 分支前先改契约与安全边界（`GameContracts.ModelInput` 的 provider/kind 枚举、`GameModelSecurity` 白名单、`ModelGateway.Result`），并补 HTTP/截止时间/凭证测试。

## 相对参考框架的差异（不要回填）

**已移除，勿加回**：代码生成、定时任务（quartz）、部门/岗位（`sys_user.dept_id` 仅预留空字段）、数据权限 `@DataScope`、多数据源（默认 HikariCP 单数据源）、服务器监控（仅缓存监控与在线用户）、旧 AI 对话（`qiluo-ai` 与 `ai_*` 三表）。

**已回补/新增**：开放注册（`POST /register` + `sys.account.registerEnabled`）、站点名/标题动态配置（`GET /site/config`）、通知公告与已读跟踪（`sys_notice_read`）、数据大屏（`/dashboard/screen`）、数据清理 SPI、多主题配色、分层限流（`sys.ratelimit.*` + 访问限流页）、文件按钮级权限、AI 游戏（本文件上一节，含联机大厅/匹配/排行榜/历史/在线会话）。

**调度**：`@EnableScheduling` 同时出现在 `QiluoApplication` 与 `GameAiConfiguration`（幂等注解）。项目现有四个 Spring 原生调度：`CleanupSchedule` 每日 04:00 数据清理、`AiJobService.recoverExpired` 固定延迟 2 秒恢复过期 AI 任务、`MatchExpiryService.sweep` 约 5 分钟（`game.match.sweep-delay-ms`）收尾过期对局、`LobbySweeper.sweep` 固定延迟 30 秒清理房间与队列。**不要引入 quartz 或任务型框架**。

## 系统级能力与约定

- **日志（`qiluo-admin/src/main/resources/logback-spring.xml`）**：三级分文件 sys-info / sys-debug / sys-error（LevelFilter 精确过滤）+ sys-user；每个 appender 按天 + 50MB 滚动、totalSizeCap 总量上限。级别唯一事实源是 `application.yml` 的 `logging.level.com.qiluo`（默认 info）；`dev.langchain4j` 与 Apache HttpClient wire/headers 日志必须保持 `off`，防止模型凭证与私有上下文泄漏。日志落盘目录由 `logback-spring.xml` 配置。业务代码规约：请求 URL/报文输出一律 `debug`，仅低频安全事件用 `info`。
- **数据清理（`/monitor/cleanup/*`）**：扩展点 `com.qiluo.common.core.cleanup.CleanupHandler`；策略存 `sys_config` 的 `sys.cleanup.<key>`（保留天数，0 停用）；只做按时间截点 DELETE，整表清空走各日志页入口。
- **站点动态配置**：`sys.site.name/title`、`sys.account.registerEnabled`、`sys.account.captchaEnabled/captchaTypes` 经 `GET /site/config` 下发；前端 `stores/site.ts` 消费。改配置后需删 Redis `sys_config:<key>` 才立即生效（旁路缓存），游戏额度保存在提交后主动失效。
- **主题配色（纯前端，localStorage `ql-settings`）**：`qiluo-ui/src/theme/presets.ts` 四预设（谷歌风/极简/极客/小清新）+ 自定义主色/语义色；`App.vue` 注入 `--ql-*` CSS 变量，深浅模式自动重算。页面不得内联颜色字面量。
- **分层限流**：`RateLimitFilter` 在 JWT 之后执行，顺序为 IP 白名单 → IP 黑名单 → 用户/IP 双 scope Lua 阶梯裁决；黑白名单分号分隔、支持 `*` 通配。429 触发全局验证码弹窗（`POST /captcha/verify`），423 为临时封禁。配置键 `sys.ratelimit.*`，管控页 `/monitor/ratelimit`。`sys.ratelimit.ipWhitelist` 命中会跳过全部限流；`sys.ratelimit.ipBlacklist` 仅作用于 API。
- **通知公告**：Markdown 内容前端 marked + DOMPurify 消毒；`/system/notice` CRUD 权限 `system:notice:*`；首页 `/dashboard/notices*` 登录即可访问。
- **文件与对象存储**：`sys_oss_config` 的 `local/aliyun/tencent/minio`；`sys_file` 只存相对 key，URL 按当前默认存储动态签发；编辑 `secret_key` 的掩码 `******` 不得覆盖真实密钥。

## 动态 RBAC 契约（新增管理页面的固定套路）

`sys_menu` 表是唯一事实源，同一棵菜单树同时驱动前端动态路由与方法级后端鉴权：

- 后端每个接口用 `@PreAuthorize("@ss.hasPermi('system:user:list')")` 声明权限字符。
- 前端不做静态业务路由：`router.beforeEach` 拉取 `/getRouters` → `filterAsyncRouter` 注入；按钮用 `v-hasPermi`。
- 权限字符前后端共用同一命名，也写在 `sys_menu.perms`。
- 游戏权限：`game:plaza:list`、`game:agent:list|add|edit|remove`、`game:match:query|play`、`system:gameModel:list|add|edit|remove|test`、`monitor:gameAi:list|edit`。`game_player` 角色默认只拿到游戏空间菜单，不含模型管理与 AI 监控。联机/排行/历史/会话/好友不新增权限字符：房间列表、排行榜、好友读端点与好友菜单用 `game:plaza:list`，房间/匹配的读取同时接受 `game:match:query|play`，写操作、开局、好友写端点与房间邀请用 `game:match:play`，历史与 `/game/sessions` 用 `game:match:query`。
- 游戏空间菜单由 `qiluo.sql` 统一初始化（自增 `menu_id` + `WHERE NOT EXISTS` 保幂等）：游戏广场、我的智能体、对局记录、隐藏的游戏详情/对局/冒险工坊/文字冒险/房间、联机大厅 `lobby`（可见）、排行榜 `leaderboard`（可见）、好友 `friends`（可见，`game/friends/index`，`game:plaza:list`）。

新增管理页面：`qiluo-system` 补 domain/mapper/service（含 XML）→ `qiluo-admin` 加 Controller → `qiluo-ui/src/api/*.ts` 封装 → `qiluo-ui/src/views/` 加页面 → `sql/` 或 `sys_menu` 追加菜单/权限 SQL。视图无需手动注册：`stores/permission.ts` 的 `import.meta.glob('@/views/**/*.vue')` 自动收录。

## 前端约定（qiluo-ui）

- Vue 3.5 + TypeScript + Naive UI（自动按需引入）+ Pinia + Vue Router 5；`src/main.ts` 仅负责挂载。
- 页面：35 个路由页（39 个 `.vue`，含 4 个页面内子组件）；store 8 个（app/dict/friendBadge/permission/settings/site/tagsView/user）；API 9 个模块（login/system/monitor/dashboard/game/gameModel/adventure/lobby/friend）；组合式函数 14 个（含 `usePolling`/`useLobby`/`useRoom`/`useLeaderboard`/`useHistory`/`useMatchSession`/`useGameMatch`/`useAdventure`/`useFriends`/`useFriendBadge`）。
- 动态路由：`infoLoaded`（不是 `roles.length`）判断初始化，避免无角色用户无限重定向；登出/401 调用 `resetRouter` 逐一移除动态路由；404 兜底最后注册；`ParentView` 中间层在路由侧拍平但侧边栏原树不动。
- 布局：侧边栏 + 顶栏搜索 + TagsView + 页脚 + 设置面板；TagsView 用 sessionStorage 持久化，`/redirect` 中转刷新；设置面板含主题预设/自定义色、字号、侧边栏、动态标题、强制桌面布局。
- 游戏请求使用独立 Axios 实例 `src/api/game.ts` / `src/api/adventure.ts` / `src/api/lobby.ts` / `src/api/friend.ts`：不套全局重试/限流重试，真实 HTTP 状态 + 业务码分别处理；棋类 AI 回合由 `useGameMatch` 串行轮询（2 秒），冒险由 `useAdventure` 只在已有在途任务时轮询，`/updates` 只读、不触发付费。联机大厅 4 秒、房间/匹配 3 秒，统一走 `usePolling`（串行、AbortController、瞬时故障退避至 15 秒）；页面隐藏不停止在场心跳，改为约 15 秒的低频只读心跳（`hidden=1`），不判离线。429/423/超时一律按瞬时故障退避重试，**不得据此停链或判玩家离线**。不要在页面里另起计时器并发请求。好友页 `useFriends` 30 秒可见轮询（隐藏暂停、刷新失败保留旧数据），布局层 `useFriendBadge` 是唯一红点摘要轮询（30 秒 silent、403/404/401 静默停止、失败保留上次值、写成功后 `nonce` 立即刷新）；`api/game.ts` 的 `gameErrorText` 对 HTTP 4xx 优先展示服务端 `response.data.msg`（string、trim 非空、≤200），401/423/429/5xx/网络超时保留既有兜底；拦截器 `rejectRequest` 是唯一 Toast 出口，页面只保留内联错误，**不再手写 `$message.error`**（重复弹窗即回归）。
- 混合记录：`listMatches` 返回 `GameMatch | AdventureMatch`；记录页和广场必须按 `gameType` 分流，冒险走 `/game/adventure/play/:id`，不得套用棋盘回放、席位或 `moves` 字段。进行中对局统一从 `GET /game/sessions` 读取“继续对局”，不要再拉整份历史。冒险正文以 `textContent`/Vue 插值展示，禁用 `v-html`。
- `npm run dev:mock`：`vite --mode mock` 加载 `src/mocks/plugin.ts`，截断 `/dev-api` 并提供 `/login`、游戏、模型、监控、联机大厅/房间/匹配/排行榜/历史、好友/房间邀请（12 端点，字段与错误码对齐真实契约，含失效邀请谓词与 presence）的本地模拟（含 `near-win/timeout/quota` 等场景）；另含单人历史写入（SOLO 终局/放弃写摘要）、种子回放与冒险种子存档；生产构建显式拒绝 mock。模拟响应带 `simulated: true`，不得当作真实成功。
- 多人口径与缺陷修复：房间开局（含 1 真人 + AI 补位练习房）`arena` 恒 `MULTI`（D3/D7）；`unratedReason` 按真实参与者数取 `humanCount<2 ? SINGLE_HUMAN : NO_HUMAN_OPPONENT`（以 `MatchSettlement.overallReason` 为准；单人口径的 `SINGLE_HUMAN` 不是 `NO_HUMAN_OPPONENT`）；`PlayerAvatar` 去 `lazy`，仅 `http(s)://` 或 `/` 开头视为图片地址，`human`/`orbit` 等非 URL 标识直接首字徽章且失败一次即回落（D2）。mock GO/CHECKERS 联机保持 `available=true`，已由 `src/mocks/go.ts` / `src/mocks/checkers.ts` 提供最小可玩引擎（GO 9/13/19 路落子/提子/自杀禁着/简单劫/连续两次虚着数子终局/认输；CHECKERS 中国跳棋相邻一步与连跳/进目标三角胜，国际跳棋强制吃子连吃/升王；全部标注 simulated、简化规则以真实后端为准，`tests/mock.goCheckers.spec.ts` 覆盖；`mocks/engine.ts` 的 `initialPosition` 第 7 参为 `variant`）。D9 对局页棋盘主题改为工具栏触发按钮 + 弹出层 `role="radiogroup"`（`BoardThemeMenu.vue`，1440×900/1024×768 工具栏单行 44px 且确认落子首屏可见）；D11 弹窗打开聚焦/关闭回焦闭环（`aria-hidden` 警告实测为 0），`VUE_ROUTER_R0004` 硬刷新告警属已知现象。
- 验证码：`src/utils/captcha/CaptchaPanel.vue` 按 `captcha.type` 分发拖拽三变体/文字点选；后端 `GET /captcha/generate`、`POST /captcha/check` 两段式，登录侧 GETDEL 一次性 ticket；限流验证码另走 `POST /captcha/verify`。
- `unplugin-auto-import` 只注入 `<script>` 作用域：模板内联 render（如 Naive UI 列 `render`）需要 `h`/`NTag` 等显式在 script 导入，不能依赖自动导入。
- 主题/颜色一律消费 `--ql-*` CSS 变量；新增预设需在 `presets.ts` 增加 light/dark token 与 `themePresets` 条目，并同步 `stores/settings.ts` 的 `ThemePresetKey` 与 `THEME_PRESET_KEYS` 白名单（设置面板按 `themePresets` 自动渲染）。

## 对象存储与文件上传

- 存储配置在 `sys_oss_config`：`local`（默认，免配置）/ `aliyun` / `tencent` / `minio`；`local` 落盘到 `application.yml` 的 `qiluo.profile`（可用 `QILUO_PROFILE` 覆盖）。
- `sys_file` 只存相对 key 等元数据；访问地址按当前默认存储动态签发（云存储预签名 URL，本地 `/profile/upload/` 静态路径）。
- 通用端点 `/common/upload|download` 已接按钮级权限 `system:file:upload|download`；上传体积 10MB/20MB。
- OSS `secret_key` 掩码是 `******`（`Constants.SECRET_MASK`）；游戏模型凭证掩码是 `********`。两者不可混用，密钥走环境变量注入。

## 测试与验证

- 后端：测试集中在 `qiluo-{system,framework,admin}/src/test/java`（测试类与执行项数量以 `mvn test` 实际输出为准），覆盖棋类引擎不变量、象棋特殊走法与循环裁决、冒险剧本/生成校验、金额/额度、叙事任务恢复、AI 托管开关与接管取消、房间/匹配/掉线裁决/积分零和/排行门槛、好友锁序/上限/有效邀请/presence/搜索转义/安全修复（`FriendServiceTest`、`FriendFixture`、`FriendMapperContractTest`）、模型 HTTP/安全边界、MVC 权限契约与持久化回归。测试不启动应用、不连接 MySQL/Redis/真实模型，使用内存 Mapper/网关替身。`GameHttpContractTest` / `GameCacheHeaderContractTest` 覆盖好友 12 路由的 401/403/200、读写权限交叉矩阵、`FriendTarget` 严格 JSON、错误映射与成功/错误响应 no-store 断言。
- 前端：Vitest（文件数与用例数以 `npm run test` 实际输出为准），覆盖 mock 服务/引擎/插件、Axios 拦截器与错误文案、各棋类棋盘交互、冒险工坊/阅读器、联机大厅/房间/排行榜/历史/轮询退避、好友页/房间邀请弹窗/红点（`views/game/__tests__/friends.spec.ts`、`tests/mock.friends.spec.ts`、`apiErrorText.spec.ts`）、多人对局与会话恢复、页面组合式逻辑（含托管回合推进与接管）与回放；`npm run test` 已包含 `src/views/game/__tests__/*.spec.ts` 与 `tests/mock*.spec.ts`。
- 改完后端至少 `mvn compile`，涉及游戏/安全/计费时跑 `mvn test`；改完前端至少 `npm run type-check`，涉及游戏页面/交互时跑 `npm run test`。**不要声称“测试通过”而没有实际命令输出**。
- 验证约定：不要擅自启动后端/前端服务；运行验证由开发者手动执行。SQL 为静态交付文件，执行前需明确授权；编译级验证可直接进行。

## 已知限制（联机/排行/历史/会话/好友）

- 狼人杀多人未开放（夜间 `state.turn` 泄露角色持有者，待修 US-18）；大厅置灰并注明“联机修复中”。
- 没有回合超时判负（只有本地策略代走）、没有观战视角切换、没有房间踢人/聊天/密码/房主改设置、没有赛季与积分衰减。
- 无 `game_player` 角色的被邀请者打开邀请链接仍是 404（路由由菜单生成，不新增免权限入口）。
- 同一出口 IP 多账号联机可能触发分层限流（用户 96/分验证码、144/分封禁）；前端按瞬时故障退避，不改限流器。
- 6 位房间号可枚举（90 万组合），加入失败由分层限流兜底；不设房间密码。
- `hostedSteps`、回放与对局动作列表只统计最近 100 步；历史列表只保留最近 90 天，统计不受清理影响。
- 联机统计的“联机桶”从账本聚合（`game_player_stats` 无 `multi_*` 列），不提供“放弃/超时未完成”细分，统一为“未完成”。
- 多人大富翁只在存活席位 ≤1 时终局；“全部真人已破产但仍有多名 AI 存活”不会额外提前结算（产品 D7 的该条未实现，属已知缺口）。
- 名单与头像来自 `sys_user`，停用/删除账号的昵称仍可能出现在旧历史行；头像 URL 原样下发由浏览器加载。
- 好友系统（2026-12-15）：失效好友申请/邀请只靠读过滤 + 惰性清理（无 TTL/巡检），房间删除/开局/解散路径未挂删邀请，孤儿邀请不显示但仍占 100 上限；仅持 `game:match:play` 的自定义角色读好友端点 403（Q-02）；`presence` 是由房间/队列/对局推断的联机活动状态，不代表登录在线；好友表未在真实 MySQL 执行验证（SQL 仅静态交付）。

## 文档维护

`wiki.md`、根 `README.md` 与 `qiluo/README.md` 是项目文档：改动数据库表、Controller 数量、游戏编排、权限字符、配置键、测试命令或目录结构后，必须同步更新对应章节、计数与引用；`路径:行号` 引用以改动后的实际文件为准。
