# 七洛（qiluo）AI 游戏管理系统知识库

> 版本 4.2.0 · SpringBoot 3.5.8 / JDK 17 / Vue 3.5 · 基础章节于 2026-10-28 核对；大富翁于 2026-10-29 更新；中国象棋与文字冒险于 2026-10-30 新增并验证；联机/排行/历史/会话于 2026-12-13 更新；好友系统（申请—同意、玩家搜索、房间邀请、红点）于 2026-12-15 增补。事实性引用格式为 `相对路径:行号`（相对仓库根目录），项目根目录为 `qiluo/`。
>
> 当前项目由两条主线组成：**轻量管理系统**（RBAC、动态路由、日志、字典/参数、公告、文件/对象存储、限流、清理、大屏、主题）与 **AI 游戏子系统**（八款纯规则引擎：五子棋/斗地主/飞行棋/大富翁/中国象棋/围棋/跳棋/狼人杀 + 文字冒险叙事子系统 + 个人智能体 + 受控模型网关 + 额度账本 + 调用监控 + 联机大厅/排行榜/历史/会话/好友 + 回放）。旧 AI 对话模块（`qiluo-ai`、`ai_*` 表、SSE 流式对话）不在代码库中；AI 游戏不是它的替代品，文字冒险也不是通用聊天。

## 目录

- **Part 1 — Onboarding（架构认知与学习路径）**
  - 1. Principal-Level Guide（资深工程师视角）
    - 1.1 两个核心架构洞察：动态 RBAC / 事件回放式 AI 对局
    - 1.2 系统架构总览
    - 1.3 数据模型：33 张表 ER 关系
    - 1.4 设计取舍：裁剪了什么、新增了什么
    - 1.5 深入阅读路线
  - 2. Zero-to-Hero 学习路径
    - Part I 技术栈基础 · Part II 代码库架构与领域模型 · Part III 开发环境与运行
    - 附录 A 术语表 · 附录 B 关键文件速查表
- **Part 2 — Getting Started（上手指南）**：项目概览 / 环境搭建与启动 / 快速参考 / 开发工作流
- **Part 3 — Deep Dive（深度剖析）**：系统架构 / 认证与安全 / 动态路由与前端权限 / 业务模块手册（系统管理 / 系统监控 / AI 游戏）/ 对象存储与文件上传 / 数据库设计 / 扩展指引 / 测试体系

---

## Part 1 — Onboarding

### 1. Principal-Level Guide

#### 1.1 两个核心架构洞察：动态 RBAC / 事件回放式 AI 对局

**洞察一：以 `sys_menu` 表为唯一事实源，同一棵菜单树同时驱动前端动态路由与方法级后端鉴权。**

前端没有硬编码的业务路由表。`router.beforeEach` 在“有 token 但尚未拉取用户信息”时调用 `/getInfo` + `/getRouters`，经 `filterAsyncRouter` 单次递归映射为 vue-router 路由并 `addRoute` 注入（`qiluo\qiluo-ui\src\router\index.ts:75-119`），侧边栏直接渲染同一棵树（`qiluo\qiluo-ui\src\layout\index.vue:106-139`）。后端每个 Controller 方法用 `@PreAuthorize("@ss.hasPermi('system:user:list')")` 声明权限字符，Spring Security 调用注册为 `"ss"` Bean 的 `PermissionService.hasPermi` 比对当前 `LoginUser` 的权限集合（`qiluo\qiluo-framework\src\main\java\com\qiluo\framework\web\service\PermissionService.java:19-39`、`qiluo\qiluo-framework\src\main\java\com\qiluo\framework\config\SecurityConfig.java:28`）。权限字符串既挂在菜单/按钮行的 `perms` 字段，也出现在前端 `v-hasPermi` 指令中，前后端共用同一套命名。

用 Python 伪代码概括登录与路由循环（仅示意）：

```python
# 循环 A：登录 → fetch routers → addRoute → render menu（前端）
token = cookie.get("Admin-Token")                 # utils/auth.ts 存取
if token and not user_store.infoLoaded:           # 路由守卫 beforeEach
    info  = GET("/getInfo")        # { user, roles, permissions }
    menus = GET("/getRouters")     # 菜单树（RouterVo 列表）
    for route in to_routes(menus): # filterAsyncRouter：单次递归映射
        router.add_route(route)    # 动态路由注入
    router.add_route(catch_all_404)                    # 兜底最后注册
    router.replace(current_path)                       # 重新解析导航
    render_sidebar(menus)          # 同一棵树直接喂给 NMenu

# 循环 B：token → Redis 会话 → SecurityContext（后端，每请求）
claims = jwt_hs512_verify(header["Authorization"], SECRET)  # 只验签名
uuid   = claims["login_user_key"]          # JWT 只携带指针，不携带身份
user   = redis.get(f"login_tokens:{uuid}") # 会话本体在 Redis，可踢人可续期
if user.expire_time - now() <= 20 * 60_000: # 滑动续期阈值
    redis.expire(f"login_tokens:{uuid}", 30 * 60)  # 刷新 30 分钟
security_context.authentication = user      # 供 @PreAuthorize("@ss...") 使用
```

这一设计的直接推论：**新增管理页面 = 加一条菜单记录 + 对应视图文件 + 权限字符**，无需改任何路由或安全配置；登出时必须逐个 `removeRoute`（`qiluo\qiluo-ui\src\router\index.ts:122-129`），否则切换账号后旧用户的页面仍可直达。判断初始化完成用的是 `infoLoaded` 而不是 `roles.length`，因为自助注册用户可以没有任何角色（`qiluo\qiluo-ui\src\stores\user.ts:12-14`）。

菜单树的三类消费方一览：

| 消费方 | 输入 | 处理位置 | 产出 |
| --- | --- | --- | --- |
| 侧边栏菜单 | 原始菜单树 | `qiluo\qiluo-ui\src\layout\index.vue:106-139` | NMenu options（跳过 hidden） |
| 动态路由 | 同一棵树 | `qiluo\qiluo-ui\src\stores\permission.ts:28-98` | RouteRecordRaw[] → addRoute |
| 后端权限集 | sys_menu.perms 列 | `qiluo\qiluo-system\src\main\java\com\qiluo\system\service\impl\SysMenuServiceImpl.java:95` | LoginUser.permissions 供 @ss.hasPermi 比对 |

**洞察二：AI 对局是“纯规则引擎 + 事件快照 + 受控模型网关”的三层结构，模型只做候选选择，永远不拥有权威状态。**

- 五款游戏引擎（五子棋、斗地主、飞行棋、大富翁、中国象棋）是无数据库、无网络、无共享可变状态的纯函数式状态机；文字冒险不进入该注册表，由独立 `AdventureService` 编排（`qiluo\qiluo-system\src\main\java\com\qiluo\system\game\engine\GameEngine.java:13-40`）。服务端持有种子、骰子、手牌和胜负；客户端只提交动作意图。
- 每次动作由 `MatchStore.apply` 深拷贝状态、校验规则、生成下一状态，写入 `game_match.payload` 并追加 `game_move` 快照事件（`qiluo\qiluo-system\src\main\java\com\qiluo\system\game\service\MatchStore.java:93`）。`commandId` 保证重试幂等，`version` 做 CAS，`ruleVersion` 阻止旧规则存档续局。
- AI 回合先由引擎生成合法候选（大富翁为有限代表集），再由 `AiDecisionService` 保留最多 64 个候选（包含必胜/必防/完整出牌等关键项），把**当前席位公开视图**、最多 12 条历史和候选发送给文本模型/决策模型，最后严格校验 `actionId`。模型失败、超时、额度不足时一律回落到 `GameEngine.chooseLocal`（`qiluo\qiluo-system\src\main\java\com\qiluo\system\game\service\AiDecisionService.java:36-83`）。

AI 回合伪代码：

```python
# 一次 AI 回合（服务端）
job = prepare_in_short_tx(owner, match_id, expected_version)   # 幂等、额度预留、任务行
if job.created:
    executor.submit(run(job.id))                               # 独立有界线程池
# run():
job = claim(job.id)                                            # QUEUED → ANALYZING
legal = engine.legal_actions(state, seat)
if len(legal) == 1: action = legal[0]                          # 规则直达
else:
    candidates = key_candidates(legal)                         # 必胜/必防/本地最优 + 截断
    text       = text_model(candidate_context)                 # 可选
    decision   = system_one(candidates, text_summary)          # 可选
    action     = validate_and_pick(decision or text or local)
finish: CAS(match.version, seat, lease)                        # 过期/迟到答案丢弃
        settle_quota(); strip_snapshot_from_job()
```

这一设计的关键取舍：**“可回放、可解释、可审计”优先于“模型自由度”**。模型不能新增动作、不能改骰子、不能读取对手手牌、不能决定胜负；所有随机结果和状态转移都可从 `game_move` 快照重放。

#### 1.2 系统架构总览

Maven 四模块单向依赖：**qiluo-admin → qiluo-framework → qiluo-system → qiluo-common**（模块声明见 `qiluo\pom.xml:46`）。运行时数据流：浏览器（5173）→ `/dev-api` 代理 → admin 控制器（8080）→ system 服务/Mapper → MySQL；framework 提供安全链、AOP、对象存储与游戏模型适配器，Redis 承载会话、缓存、限流与验证码 ticket。

```mermaid
flowchart TB
    subgraph FE["表现层 qiluo-ui：Vue 3.5 + Naive UI（开发端口 5173）"]
        V["35 个路由页（system/monitor/game）+ 4 个页面内子组件"] --> ST["Pinia stores：app/dict/friendBadge/permission/settings/site/tagsView/user"]
        ST --> API["9 个 api 模块：login/system/monitor/dashboard/game/gameModel/adventure/lobby/friend"]
        MOCK["dev:mock：Vite 插件 + 本地游戏模拟服务"] -.仅开发.-> API
    end
    subgraph ADM["接口层 qiluo-admin：29 个 REST Controller + 1 个游戏异常 Advice（8080）"]
        C["system/* · monitor/* · common/* · system/game/*"]
    end
    subgraph FRW["基础设施层 qiluo-framework"]
        S["Security 过滤链 · JWT · 多形态验证码 · 注册服务 · 分层限流"]
        O["OssFactory · 本地/S3 存储客户端"]
        G["GameModelGateway · GameModelSecurity · SafeModelHttp · LangChainTextClient / SystemOneClient · gameAiExecutor"]
    end
    subgraph SYSM["业务层 qiluo-system"]
        SV["15 组系统 Service + 6 个游戏服务类"]
        EN["3 个纯规则引擎（Gomoku/Doudizhu/Aeroplane）"]
        MP["21 Mapper 接口 + 21 MapperXML"]
    end
    COM["通用层 qiluo-common：AjaxResult/TableDataInfo/常量枚举/清理 SPI/注解/工具/XSS + 游戏契约/API/模型 SPI"]
    DB[("MySQL：33 张表（15 sys_* + 18 game_*）")]
    API -- "/dev-api 代理转发至 8080" --> C
    C --> S
    C --> SV
    C --> G
    S --> SV
    G --> SV
    SV --> MP
    EN --> SYSM
    MP --> DB
```

依赖方向（编译期）：`qiluo-admin` 依赖 `qiluo-framework`；`qiluo-framework` 依赖 `qiluo-system`（对象存储与游戏网关均使用 system 的类型）；四个模块均依赖 `qiluo-common`。`qiluo-common` 中的 `common.game` 只放契约与 SPI，不反向依赖 system/framework。

模块职责与依赖一览：

| 模块 | 职责 | 代表性内容 | 依赖 |
| --- | --- | --- | --- |
| qiluo-common | 通用层 | AjaxResult/TableDataInfo/BaseEntity、常量与枚举、CleanupHandler 清理 SPI、@Excel/@Log、XSS/Referer/Repeatable 过滤器、`common.game` 契约/API/SPI | 无（最底层） |
| qiluo-system | 业务层 | 15 组系统 Service、17 Mapper + XML、domain、数据清理编排；游戏纯规则引擎、`GameMapper`、`GameServiceImpl`/`MatchStore`/`AiJobService`/`AiBillingService`/`AiDecisionService`/`GameModelServiceImpl`；`game.lobby` 含 `FriendServiceImpl`/`FriendMapper`（好友/申请/邀请） | common |
| qiluo-framework | 基础设施层 | Security 过滤链、JWT/登录/注册、AOP、分层限流、OssFactory、Redis/线程池；游戏模型网关、出站安全、LangChain4j/System One 适配器、gameAiExecutor | system、common |
| qiluo-admin | Web 入口 | QiluoApplication（@EnableScheduling）、29 Controller、GameExceptionAdvice、application.yml、logback-spring.xml、验证码背景图、游戏严格 JSON 转换器 | framework、common |
| qiluo-ui | 前端应用 | Vue 3.5 SPA：35 个路由页、8 个 store、9 个 api 模块、主题预设、游戏组件与 dev:mock 模拟服务 | 独立 npm 工程 |

#### 1.3 数据模型：33 张表 ER 关系

`qiluo\sql\qiluo.sql`（958 行）是唯一数据库脚本：33 表一体化（15 张 `sys_*` + 18 张 `game_*`，含全部游戏菜单、`game_player` 授权、12 个游戏配置键与好友表，原四个增量脚本已合并移除）。基础表使用固定菜单 ID；游戏菜单使用自增 ID + `WHERE NOT EXISTS` 幂等插入；脚本含 `DROP TABLE`，仅用于全新空库安装，严禁已有库重跑。

```mermaid
erDiagram
    sys_user ||--o{ sys_user_role : "user_id"
    sys_role ||--o{ sys_user_role : "role_id"
    sys_role ||--o{ sys_role_menu : "role_id"
    sys_menu ||--o{ sys_role_menu : "menu_id"
    sys_dict_type ||--o{ sys_dict_data : "dict_type（逻辑外键）"
    sys_oss_config ||--o{ sys_file : "file_type = config_key"
    sys_notice ||--o{ sys_notice_read : "notice_id"
    sys_user ||--o{ sys_notice_read : "user_id"
    sys_user {
        bigint user_id PK
        varchar user_name "登录名"
        varchar password "BCrypt 散列"
        bigint dept_id "预留字段，idx_dept_id 索引"
        char del_flag "0存在 2删除"
    }
    sys_role {
        bigint role_id PK
        varchar role_key "权限字符，如 admin/game_player"
        char status "0正常 1停用"
    }
    sys_menu {
        bigint menu_id PK
        varchar menu_name "菜单名"
        varchar path "路由地址"
        varchar component "组件路径 system/user/index"
        varchar perms "权限字符 system:user:list"
        char menu_type "M目录 C菜单 F按钮"
    }
    sys_user_role
    sys_role_menu
    sys_dict_type
    sys_dict_data
    sys_config
    sys_oper_log
    sys_logininfor
    sys_oss_config
    sys_file
    sys_notice
    sys_notice_read
    sys_rate_limit_log
```

游戏表关系（逻辑外键为主，未建数据库外键）：

```mermaid
erDiagram
    sys_user ||--o{ game_agent : "user_id"
    sys_user ||--o{ game_match : "user_id"
    sys_user ||--o{ game_ai_job : "user_id"
    sys_user ||--o{ game_ai_call : "user_id"
    sys_user ||--o{ game_ai_usage_daily : "user_id + usage_date"
    sys_user ||--o{ game_match_player : "user_id"
    sys_user ||--o{ game_player_stats : "user_id + game_type"
    sys_user ||--o{ game_rating_log : "user_id"
    sys_user ||--o{ game_room_member : "user_id"
    sys_user ||--o{ game_match_queue : "user_id"
    game_match ||--o{ game_move : "match_id"
    game_match ||--o{ game_ai_job : "match_id"
    game_match ||--o{ game_ai_call : "match_id（可空）"
    game_match ||--o{ game_match_player : "match_id"
    game_match ||--o{ game_rating_log : "match_id"
    game_room ||--o{ game_room_member : "room_id"
    game_room ||--o{ game_match : "match_id（开局后）"
    sys_user ||--o{ game_friend : "user_id / friend_id（双向各一行）"
    sys_user ||--o{ game_friend_request : "from_user_id / to_user_id（仅待处理）"
    sys_user ||--o{ game_room_invite : "from_user_id / to_user_id（仅待处理）"
    game_room ||--o{ game_room_invite : "room_id（仅待处理）"
    game_model_config ||--o{ game_agent : "payload 内 textModelId/decisionModelId（逻辑引用）"
    game_agent {
        bigint id PK
        bigint user_id
        longtext payload "名称/头像/性格/难度/模型ID"
    }
    game_model_config {
        bigint id PK
        longtext payload "不含凭证的配置JSON"
        text credential "env:变量名 或 gcm:v1:密文"
        bigint version
    }
    game_match {
        varchar id PK "UUID"
        bigint user_id
        varchar command_id "开局幂等键"
        varchar game_type "GOMOKU/DOUDIZHU/AEROPLANE"
        varchar status "PLAYING/FINISHED/ABANDONED"
        bigint version "CAS 版本"
        longtext payload "完整局面与席位快照"
    }
    game_move {
        bigint id PK
        varchar match_id
        bigint seq "局内序号"
        varchar command_id
        longtext payload "动作/快照/决策诊断"
    }
    game_ai_job {
        varchar id PK "UUID"
        varchar match_id
        bigint version "请求时版本"
        int seat
        varchar phase "QUEUED/ANALYZING/DECIDING/COMPLETED/FALLBACK/CANCELLED"
        datetime lease_until
    }
    game_ai_call {
        bigint id PK
        bigint user_id
        varchar match_id "测试为空"
        longtext payload "脱敏计量"
    }
    game_ai_usage_daily {
        bigint user_id PK
        date usage_date PK
        bigint calls "已用+预留"
        bigint tokens "已用+预留"
    }
    game_room {
        varchar id PK "房间UUID"
        char code "6位房间号，唯一"
        varchar game_type
        varchar status "WAITING/COUNTDOWN/PLAYING"
        bigint host_user_id
        datetime auto_start_at "匹配房倒计时"
        varchar match_id "开局后的对局"
    }
    game_room_member {
        bigint id PK
        varchar room_id
        bigint user_id "UNIQUE，一人一房"
        int seat_no "1 基展示槽位"
        tinyint ready
        datetime last_seen "在场判定"
    }
    game_match_queue {
        bigint user_id PK "一人一队"
        varchar game_type
        varchar variant
        int players "池键"
        datetime enqueued_at "配对锚点"
    }
    game_match_player {
        bigint id PK
        varchar match_id
        bigint user_id "UNIQUE(match,user)"
        int seat "0 基，UNIQUE(match,seat)"
        varchar outcome "WIN/LOSS/DRAW/UNFINISHED"
        tinyint rated
        int rating_delta
    }
    game_player_stats {
        varchar game_type PK
        bigint user_id PK
        int rating "天梯分"
        int rated_played
        int ai_wins
    }
    game_rating_log {
        bigint id PK
        varchar match_id
        bigint user_id "UNIQUE(match,user)"
        tinyint scored
        int delta
        text pair_detail "成对明细，仅供复算"
    }
    game_rating_pair_daily {
        varchar game_type PK
        date rating_day PK "UTC 日"
        bigint user_low PK
        bigint user_high PK
        int cnt "含被上限跳过的对局"
    }
    game_friend {
        bigint user_id PK "关系拥有者"
        bigint friend_id PK "好友"
        datetime create_time "成为好友时间"
    }
    game_friend_request {
        bigint from_user_id PK "申请人"
        bigint to_user_id PK "被申请人"
        datetime create_time "申请时间"
        datetime update_time
    }
    game_room_invite {
        bigint id PK
        varchar room_id "房间UUID"
        bigint from_user_id "邀请人"
        bigint to_user_id "被邀请人 uk(room,to)"
        datetime create_time
    }
```

33 张表索引（建表行号均出自 `qiluo\sql\qiluo.sql`）：

| 表 | 建表行 | 用途 | 关键点 |
| --- | --- | --- | --- |
| sys_user | qiluo.sql:15 | 用户 | dept_id 预留、del_flag 逻辑删、BCrypt 密码 |
| sys_role | qiluo.sql:50 | 角色 | role_key 权限字符、轻量版无 data_scope 列 |
| sys_menu | qiluo.sql:77 | 菜单/权限 | M/C/F 三型、perms 列驱动双端鉴权 |
| sys_user_role | qiluo.sql:201 | 用户-角色关联 | 复合主键 |
| sys_role_menu | qiluo.sql:217 | 角色-菜单关联 | 授权即写入此表 |
| sys_oper_log | qiluo.sql:304 | 操作日志 | @Log 切面异步写入 |
| sys_dict_type | qiluo.sql:332 | 字典类型 | 缓存 sys_dict:{type} |
| sys_dict_data | qiluo.sql:361 | 字典数据 | dict_type 字符串逻辑关联 |
| sys_config | qiluo.sql:409 | 系统参数 | sys_config:{key} 旁路缓存；游戏额度也存此表 |
| sys_logininfor | qiluo.sql:451 | 登录日志 | 登录/登出全量记录 |
| sys_oss_config | qiluo.sql:471 | 存储配置 | config_key 路由 + status 默认标记 |
| sys_file | qiluo.sql:501 | 文件元数据 | 仅存相对 file_key，URL 动态签发 |
| sys_notice | qiluo.sql:523 | 通知公告 | 内容为 Markdown |
| sys_notice_read | qiluo.sql:541 | 公告已读记录 | uk_notice_user 唯一 |
| sys_rate_limit_log | qiluo.sql:561 | 限流日志 | 验证码/封禁/黑名单三类事件 |
| game_model_config | qiluo.sql:584 | 模型配置 | payload 不含凭证；credential 只存 env 引用或 AES-GCM 密文 |
| game_agent | qiluo.sql:595 | 个人智能体 | 每用户最多 100 个（服务端限制） |
| game_match | qiluo.sql:606 | 游戏对局 | UUID 主键、uk_match_command 开局幂等、version CAS |
| game_move | qiluo.sql:623 | 动作事件 | uk_match_seq、uk_match_command 双唯一；回放数据源 |
| game_ai_job | qiluo.sql:636 | AI 任务 | uk_job_turn(match,version,seat) 保留；新增 kind/request_key 与 (match_id,kind,request_key) 唯一键，叙事任务 seat 为空 |
| game_adventure_content | qiluo.sql:678 | 冒险正文分块 | uk_adventure_content_seq(match_id,seq)；只存已审核/内置正文，按游标分页 |
| game_ai_call | qiluo.sql:657 | 模型调用账单 | 脱敏计量，测试记录 match_id 为空 |
| game_ai_usage_daily | qiluo.sql:669 | 每日额度账本 | (user_id,usage_date) 主键，账本不参与清理 |
| game_room | qiluo.sql:690 | 联机房间 | UUID 主键、uk_room_code(6 位)、status/auto_start_at/match_id |
| game_room_member | qiluo.sql:711 | 房间成员 | uk_room_member_user(一人一房)、uk_room_member_seat(room,seat_no)、last_seen 判在场 |
| game_match_queue | qiluo.sql:726 | 匹配队列 | 主键 user_id（一人一队）、池键 (game_type,variant,players,enqueued_at) |
| game_match_player | qiluo.sql:740 | 对局真人参与者 | uk(match,user)、uk(match,seat)；outcome/end_reason/rated/rating_delta/left_early |
| game_player_stats | qiluo.sql:758 | 玩家统计 | 主键 (game_type,user_id)；rating/rated_*/ai_*，无 multi_* 列 |
| game_rating_log | qiluo.sql:782 | 天梯积分流水 | 每局每人一行、uk(match,user)、scored/unscored_reason/side/delta/rule/pair_detail；账本不清理 |
| game_rating_pair_daily | qiluo.sql:805 | 同对手每日计数 | 主键 (game_type,rating_day,user_low,user_high)，超限逐对跳过 |
| game_friend | qiluo.sql:815 | 好友关系 | 双向各一行、PK(user_id,friend_id)；无 status 列，删关系即物理删 |
| game_friend_request | qiluo.sql:825 | 待处理好友申请 | PK(from_user_id,to_user_id) 同向唯一；反向互斥由双人锁保证，无 DB 约束 |
| game_room_invite | qiluo.sql:836 | 待处理房间邀请 | PK(id)、uk_room_invite_target(room_id,to_user_id) 同房同被邀请人唯一；无 TTL |

时间约定：数据源 `connection-init-sql` 固定数据库会话为 UTC（`qiluo\qiluo-admin\src\main\resources\application.yml:48-49`），游戏业务时间使用 `Clock.systemUTC()` 与 SQL `UTC_TIMESTAMP()`，避免应用时钟与数据库 `NOW()` 不一致。

#### 1.4 设计取舍：裁剪了什么、新增了什么

qiluo 的定位仍是“中小型管理系统的精简起点”，其价值不在加法而在减法。已移除清单保持不变：

| 移除项 | 原因 | 留下的痕迹 |
| --- | --- | --- |
| 代码生成（gen 模块与 gen_* 表） | 一次性脚手架，运行时无用 | 加回只需补 qiluo-generator 模块 |
| 定时任务（quartz 与 sys_job 表） | 中小系统多由外部调度 | 移除整个 quartz 依赖树；现有四个 Spring `@Scheduled`（清理/任务恢复/对局过期/房间队列巡检） |
| 部门/岗位（dept/post） | 数据权限的最大复杂度来源 | `sys_user.dept_id` 预留（`qiluo\sql\qiluo.sql:17`），回填指引见 `qiluo\README.md:62-68` |
| 数据权限 @DataScope | 依赖部门树 | service/mapper 无 data_scope 过滤 |
| 多数据源（Druid/dynamic-datasource） | 单库足够 | Spring Boot 默认 HikariCP（`qiluo\qiluo-admin\src\main\resources\application.yml:41-49`） |
| 服务器监控（Server/oshi） | 运维平台职责 | 仅保留缓存监控与在线用户 |
| 旧 AI 对话（qiluo-ai 与 ai_* 三表） | 通用聊天/SSE 与轻量定位冲突 | 不在代码库；AI 游戏是新的、受约束的模型使用方式 |

**新增能力**：

- 通知公告、开放注册、站点动态配置、数据大屏、分层限流、数据清理 SPI、四主题配色。
- AI 游戏：八款规则引擎、个人智能体、模型注册表、模型连通性测试、每用户额度、AI 调用监控、对局回放/策略摘要。
- 联机与社交：联机大厅（房间/匹配）、多人对局（参与者表 + 按请求者席位投影 + 掉线裁决）、成对 Elo 天梯与人机榜、可筛选分页历史与个人统计、Redis 在场 + DB 可续期的在线会话。
- 好友与房间邀请：好友申请—同意、玩家搜索、房间邀请（发送/撤回/接受/拒绝）、侧栏与大厅红点；3 张好友表仅存待处理、终态即删，不新增权限字符与配置键。
- 测试体系：JUnit 5 + Mockito + JaCoCo（后端），Vitest + happy-dom + @vue/test-utils（前端），dev:mock 本地模拟服务。

技术选型差异：前端使用 **Naive UI**（按需自动注册，`qiluo\qiluo-ui\vite.config.ts:15-29`），而非 Element Plus；持久层坚持**原生 MyBatis + PageHelper**，所有 SQL 显式可审；游戏引擎不使用数据库/网络，模型层只通过 `ModelGateway` 访问外部服务。

运维化取向仍然克制：**调度**不使用任务型框架，现有四个 Spring 原生 `@Scheduled`——`CleanupSchedule` 每日 04:00 清理、`AiJobService.recoverExpired` 固定延迟 2 秒恢复过期任务、`MatchExpiryService.sweep` 约 5 分钟（`game.match.sweep-delay-ms`）收尾过期对局、`LobbySweeper.sweep` 固定延迟 30 秒清理房间与队列；**日志治理**靠 logback 三级分文件 + 50MB/天滚动 + totalSizeCap；**游戏模型日志**额外关闭 `dev.langchain4j` 与 Apache HttpClient wire/headers。

**文档同步**：`qiluo\README.md` 已于 2026-12-17 更新为单一 `qiluo.sql`、`CaptchaPanel.vue` 多形态验证码与界面截图（`qiluo/docs/screenshots/`）；细节仍以本 wiki 与根 `AGENTS.md` 为准。

#### 1.5 深入阅读路线

按依赖顺序读，每个文件都建立在前一个的概念之上：

1. `qiluo\qiluo-framework\src\main\java\com\qiluo\framework\config\SecurityConfig.java:93-128` — 过滤链拓扑：无状态、放行名单、JWT 过滤器与分层限流过滤器插入点。
2. `qiluo\qiluo-framework\src\main\java\com\qiluo\framework\web\service\TokenService.java:62-141` — 令牌三件套：getLoginUser / createToken / verifyToken（HS512），理解“JWT 只是指针”。
3. `qiluo\qiluo-framework\src\main\java\com\qiluo\framework\web\service\SysLoginService.java:65-102` — 登录编排：验证码 → 前置校验 → AuthenticationManager → 发 token。
4. `qiluo\qiluo-system\src\main\java\com\qiluo\system\service\impl\SysMenuServiceImpl.java:137-188` — selectMenuTreeByUserId / buildMenus：菜单行如何变成 RouterVo 路由树。
5. `qiluo\qiluo-ui\src\router\index.ts:75` — 前端守卫：infoLoaded + generateRoutes + addRoute 的编排与登出清理。
6. `qiluo\qiluo-ui\src\stores\permission.ts:28` — filterAsyncRouter：一棵树两用（侧边栏 + 路由），ParentView 拍平与 404 兜底。
7. `qiluo\qiluo-system\src\main\java\com\qiluo\system\game\service\GameServiceImpl.java:33` — 对局应用服务：归属、幂等命令、CAS、开局/动作/设置/放弃/回放。
8. `qiluo\qiluo-system\src\main\java\com\qiluo\system\game\service\AiJobService.java:33` — AI 任务：唯一任务、额度预留、租约、迟到丢弃、过期恢复。
9. `qiluo\qiluo-framework\src\main\java\com\qiluo\framework\game\SafeModelHttp.java:34` — 出站边界：DNS 固定、禁重定向/重试、单调时钟总期限、1MB 响应上限。
10. `qiluo\qiluo-system\src\main\java\com\qiluo\system\game\service\AiDecisionService.java:36` — 候选生成、模型协作、严格输出校验、本地接管。

第二轮进阶阅读（按子系统）：`qiluo\qiluo-framework\src\main\java\com\qiluo\framework\web\service\SysPermissionService.java`（权限聚合）、`...\oss\OssFactory.java`（存储路由）、`...\aspectj\LogAspect.java`（AOP 写日志）、`qiluo\qiluo-common\src\main\java\com\qiluo\common\core\cleanup\CleanupHandler.java`（清理 SPI）、`qiluo\qiluo-system\src\main\java\com\qiluo\system\game\engine\`（三款规则）、`...\service\AiBillingService.java`（额度账本）、`qiluo\qiluo-ui\src\theme\presets.ts`（主题 token）、`qiluo\qiluo-ui\src\composables\useGameMatch.ts`（AI 回合轮询）、`qiluo\qiluo-ui\src\mocks\service.ts`（本地模拟服务）。

### 2. Zero-to-Hero 学习路径

#### Part I 技术栈基础

后端版本坐标（`qiluo\pom.xml:7-54`）：Java 17、SpringBoot 3.5.8、mybatis-spring-boot-starter 3.0.5、pagehelper 2.1.1、jjwt 0.9.1、AWS S3 SDK 2.25.60、tianai-captcha 1.5.2、LangChain4j 1.22.0（BOM）、Apache HttpClient5、JUnit 5/Mockito（spring-boot-starter-test）、JaCoCo 0.8.13、Surefire 3.5.4。前端版本坐标（`qiluo\qiluo-ui\package.json`）：Vue 3.5.40、Naive UI 2.45.3、Pinia 4.0.2、Vue Router 5.2.0、Vite 8.1.5、TypeScript 6.0、vue-tsc 3.3.7、marked + dompurify、Vitest 5、Playwright 依赖（但无配置/用例），Node 要求 `^22.18.0 || >=24.12.0`。

如果你来自 Python 世界，功能对位如下：

| 能力 | qiluo（Java 侧） | Python 生态对位 |
| --- | --- | --- |
| Web 框架 | SpringBoot 3.5.8 + Spring MVC | Django / FastAPI |
| ORM | MyBatis（手写 SQL）+ PageHelper 分页 | SQLAlchemy / Django ORM |
| 认证 | Spring Security 过滤链 + JWT + Redis 会话 | django.contrib.auth / fastapi-jwt |
| 依赖注入 | IoC 容器（@Autowired / @Component） | FastAPI Depends / Injectable |
| 校验 | jakarta Validation + @Xss + 游戏严格 Jackson | pydantic |
| 连接池 | HikariCP | psycopg pool |
| 缓存客户端 | Spring Data Redis + Lettuce | redis-py |
| 模型调用 | LangChain4j OpenAiChatModel + 自写 System One 适配器 | openai / httpx |
| 测试 | JUnit 5 + Mockito + JaCoCo | pytest + pytest-cov |
| 打包运行 | `mvn package` → fat jar | gunicorn/uvicorn + systemd |

前端若来自 React 世界：

| 能力 | qiluo（Vue 侧） | React 对位 |
| --- | --- | --- |
| 视图框架 | Vue 3.5 `<script setup>` SFC | React 18 函数组件 |
| UI 库 | Naive UI（NaiveUiResolver 按需注册） | Ant Design / MUI |
| 状态 | Pinia setup store | Zustand / Redux Toolkit |
| 路由 | Vue Router 5（守卫 + addRoute） | React Router loaders |
| 构建 | Vite 8（HMR、manualChunks 分包） | Vite 通用 |
| 类型 | vue-tsc 构建前类型检查 | tsc |
| 测试 | Vitest + happy-dom + @vue/test-utils | Vitest + jsdom + Testing Library |

学习自检（能回答即完成 Part I）：

1. 禁用 session（STATELESS）后为何仍能“踢人下线”？（会话本体在 Redis，JWT 只是指针，删 key 即踢）
2. PageHelper 分页为何必须在 Service 层紧贴查询调用？（ThreadLocal 只对紧跟的第一条 SQL 生效）
3. 为什么用 BCrypt 而非 MD5/SHA-256？（自适应盐 + 慢散列，抵御彩虹表与暴力破解）
4. `infoLoaded` 与 `roles.length` 的区别是什么？（无角色用户不能用角色数判断初始化，否则守卫无限重定向）
5. 游戏对局为什么必须用 `version` + `commandId` 双保险？（版本防并发覆盖，命令 ID 防网络重试重复执行）
6. 模型失败为什么不能直接抛错给玩家？（规则引擎必须能本地接管，玩法不被外部模型可用性绑架）
7. 为什么模型调用必须关闭重试？（一次调用对应一次账单；重试会重复计费且可能重复落子）

#### Part II 代码库架构与领域模型

领域模型包含基础 15 表（`sys_*`）与游戏 18 表（`game_*`，含冒险正文、联机/统计 7 表与好友 3 表）。代码分层与之一一对应：`qiluo-common` 提供 `BaseEntity`、`AjaxResult`/`TableDataInfo`、游戏契约/SPI；`qiluo-system` 的 domain/mapper/service 按表组织，游戏引擎独立在 `system.game.engine`；`qiluo-admin` 的 Controller 只做参数校验与编排。业务域与“表-类-页面”对应关系：

| 业务域 | 表 | 后端核心类 | 前端入口 |
| --- | --- | --- | --- |
| RBAC | sys_user/role/menu/user_role/role_menu | SysUserServiceImpl、SysRoleServiceImpl、SysMenuServiceImpl | views/system/user、role、menu |
| 字典与参数 | sys_dict_type、sys_dict_data、sys_config | SysDictTypeServiceImpl、SysDictDataServiceImpl、SysConfigServiceImpl | views/system/dict、config |
| 日志 | sys_oper_log、sys_logininfor | SysOperLogServiceImpl、SysLogininforServiceImpl | views/monitor/operlog、logininfor |
| 存储 | sys_oss_config、sys_file | SysOssConfigServiceImpl、SysFileServiceImpl、OssFactory | views/system/oss、file |
| 公告/大屏 | sys_notice、sys_notice_read | SysNoticeServiceImpl、DashboardServiceImpl | views/system/notice、system/screen、dashboard |
| 限流 | sys_rate_limit_log | RateLimitService、SysRateLimitLogServiceImpl、RateLimitFilter | views/monitor/ratelimit |
| 清理 | 无新表（information_schema + sys_config） | DataCleanupServiceImpl、CleanupSchedule、CleanupHandler 各实现 | views/monitor/cleanup |
| AI 游戏 | game_model_config/agent/match/move/ai_job/ai_call/usage_daily | GameServiceImpl、MatchStore、AiJobService、AiBillingService、AiDecisionService、GameModelServiceImpl、八引擎 | views/game/*、system/gameModel、monitor/gameAi |
| 联机与排行 | game_room/room_member/match_queue/match_player/player_stats/rating_log/rating_pair_daily | RoomService、MatchmakingService、MatchSettlement、RatingCalculator、LeaderboardServiceImpl、HistoryService、LobbySessionService | views/game/lobby、room、leaderboard、history、plaza |
| 好友与邀请 | game_friend/friend_request/room_invite | FriendServiceImpl、FriendMapper、FriendRows | views/game/friends、components/game/RoomInviteDialog |

#### Part III 开发环境与运行

前置：JDK 17、Node `^22.18.0 || >=24.12.0`（`qiluo\qiluo-ui\package.json:46-48`）、MySQL 5.7/8.0、Redis。**后端启动必须注入环境变量**：`QILUO_DB_PASSWORD`、`QILUO_TOKEN_SECRET` 无默认值；数据库 URL/用户、Redis、profile 路径有默认值或可覆盖。步骤：

```bash
# 1. 建库导库（唯一 SQL，全新空库执行；已含 33 表与游戏菜单/配置）
mysql -uroot -p qiluo_ai_games_db < qiluo/sql/qiluo.sql

# 2. 环境变量（示例）
export QILUO_DB_PASSWORD=your-password
export QILUO_TOKEN_SECRET=your-very-long-hs512-secret
# 可选：QILUO_DB_URL / QILUO_DB_USER / QILUO_REDIS_HOST / QILUO_REDIS_PORT / QILUO_REDIS_PASSWORD / QILUO_PROFILE

# 3. 后端：打包并运行（默认端口 8080；mvn package 会先跑测试）
mvn package
java -jar qiluo-admin/target/qiluo-admin.jar

# 4. 前端：开发模式（默认端口 5173）
cd qiluo-ui && npm i && npm run dev

# 5. 纯前端模拟（不连后端/模型）
npm run dev:mock
```

前端所有请求带 `VITE_APP_BASE_API=/dev-api` 前缀（`qiluo\qiluo-ui\.env.development:3`），vite 代理到 `http://localhost:8080` 并转发时剥掉前缀（`qiluo\qiluo-ui\vite.config.ts:35-45`）；生产构建使用 `.env.production` 的 `/prod-api`（需按部署调整）。默认管理员账号为 `admin`（初始密码见 README 与 `qiluo.sql` 初始化数据）；普通角色 `common` 存在但未绑定用户，`game_player` 角色由 `qiluo.sql` 创建、也不自动分配。生产构建 `npm run build` 先跑 `vue-tsc` 类型检查再 vite 打包，产物在 `qiluo-ui/dist`。

启动排障速查：

| 症状 | 排查点 |
| --- | --- |
| 启动即失败，提示占位符无法解析 | `QILUO_DB_PASSWORD` / `QILUO_TOKEN_SECRET` 未设置 |
| 后端启动报 Redis 连接失败 | `application.yml:60-72` 的 host/port/password |
| 登录页验证码不显示 / 某类型生成失败 | `captcha.init-default-resource`、背景图目录 `qiluo\qiluo-admin\src\main\resources\captcha\bg\`、点选字体 `classpath:META-INF/fonts/SIMSUN.TTC`；类型配置见 `sys.account.captchaTypes` |
| 旧 token 全部 401 | Redis `login_tokens:*` 被清空或 `QILUO_TOKEN_SECRET` 变更 |
| 新加页面 404 | 菜单组件路径必须对应真实视图文件（`import.meta.glob` 注册表），组件路径不带 `.vue` |
| 上传报大小超限 | `application.yml:50-53` 的 multipart 限制 |
| 游戏模型保存/额度保存报“请先执行游戏增量迁移” | 未导入 `sql/qiluo.sql`（`sys.game.quota` 行不存在） |
| 游戏模型一直本地接管 | `game.ai.allowed-origins` 为空、凭证未配置、模型未开放或额度不足 |
| 游戏模型请求被拒 | 源站不在部署白名单、非 HTTPS 且未授权私网、DNS 解析到私网/元数据地址 |

#### 附录 A 术语表

| 术语 | 一句话定义 | 代码位置 |
| --- | --- | --- |
| RBAC | 用户-角色-权限三层授权模型，本系统权限粒度到按钮 | `qiluo\sql\qiluo.sql:13-230` |
| JWT | 无状态令牌，payload 含 uuid 与用户名，只作为 Redis 会话取件码 | `qiluo\qiluo-framework\src\main\java\com\qiluo\framework\web\service\TokenService.java:114` |
| HS512 | HMAC-SHA512 JWT 签名算法，密钥在 `QILUO_TOKEN_SECRET` | `qiluo\qiluo-framework\src\main\java\com\qiluo\framework\web\service\TokenService.java:178-182` |
| BCrypt | 密码自适应散列，Spring Security 提供 Encoder Bean | `qiluo\qiluo-framework\src\main\java\com\qiluo\framework\config\SecurityConfig.java:131-135` |
| Lettuce | Spring Data Redis 默认客户端（Netty 异步） | `qiluo\qiluo-admin\src\main\resources\application.yml:60-72` |
| HikariCP | Spring Boot 默认 JDBC 连接池，替代 Druid | `qiluo\qiluo-admin\src\main\resources\application.yml:41-49` |
| PageHelper | MyBatis 物理分页插件，`startPage()` ThreadLocal 生效一次 | `qiluo\pom.xml:28` |
| AjaxResult | `HashMap` 风格统一响应 `{code,msg,data...}` | `qiluo\qiluo-common\src\main\java\com\qiluo\common\core\domain\AjaxResult.java` |
| TableDataInfo | 分页列表统一响应 `{total,rows,code,msg}` | `qiluo\qiluo-common\src\main\java\com\qiluo\common\core\page\TableDataInfo.java` |
| RouterVo | 后端下发的动态路由对象（path/name/component/children/meta） | `qiluo\qiluo-system\src\main\java\com\qiluo\system\domain\vo\RouterVo.java` |
| MetaVo | 路由 meta（title/icon/noCache/link） | `qiluo\qiluo-system\src\main\java\com\qiluo\system\domain\vo\MetaVo.java` |
| LoginUser | Redis 会话本体：SysUser + 权限集 + 过期时间 + 浏览器信息 | `qiluo\qiluo-common\src\main\java\com\qiluo\common\core\domain\model\LoginUser.java` |
| SecurityContext | Spring Security 线程级认证上下文，过滤器负责填充 | `qiluo\qiluo-framework\src\main\java\com\qiluo\framework\security\filter\JwtAuthenticationTokenFilter.java` |
| @PreAuthorize | 方法级安全注解，配合 @EnableMethodSecurity 生效 | `qiluo\qiluo-framework\src\main\java\com\qiluo\framework\config\SecurityConfig.java:28` |
| @ss.hasPermi | 自定义 SpEL，`ss` Bean 比对 LoginUser 权限集 | `qiluo\qiluo-framework\src\main\java\com\qiluo\framework\web\service\PermissionService.java:27` |
| tianai-captcha | 行为验证码库（1.5.2），SLIDER/ROTATE/CONCAT/WORD_IMAGE_CLICK 四类 | `qiluo\pom.xml:37` |
| GETDEL 防重放 | Redis 原子“取出即删除”，验证码 ticket 只能用一次 | `qiluo\qiluo-framework\src\main\java\com\qiluo\framework\web\service\SysLoginService.java:112-133` |
| ticket | 验证码校验通过后签发的一次性凭证，2 分钟有效 | `qiluo\qiluo-admin\src\main\java\com\qiluo\web\controller\common\CaptchaController.java:162-167` |
| oss config_key | 存储配置路由键：local/aliyun/tencent/minio | `qiluo\sql\qiluo.sql:491-494` |
| presigned URL | S3 预签名临时访问 URL，按当前默认存储动态签发 | `qiluo\qiluo-framework\src\main\java\com\qiluo\framework\oss\S3StorageClient.java:68-77` |
| S3 SDK | AWS S3 v2 SDK，一套 API 兼容多家云存储 | `qiluo\pom.xml:32` |
| STATELESS | 不建 HttpSession，完全依赖 token | `qiluo\qiluo-framework\src\main\java\com\qiluo\framework\config\SecurityConfig.java:105` |
| 滑动续期 | 距过期不足 20 分钟自动重置 30 分钟有效期 | `qiluo\qiluo-framework\src\main\java\com\qiluo\framework\web\service\TokenService.java:133-141` |
| AsyncManager | 单线程池异步任务管理器，日志落库不阻塞请求 | `qiluo\qiluo-framework\src\main\java\com\qiluo\framework\manager\AsyncManager.java` |
| LogAspect | @Log 注解切面，记录操作日志（含异常与耗时） | `qiluo\qiluo-framework\src\main\java\com\qiluo\framework\aspectj\LogAspect.java:42` |
| RateLimiter | @RateLimiter 注解 + Redis 限流切面（IP/默认） | `qiluo\qiluo-framework\src\main\java\com\qiluo\framework\aspectj\RateLimiterAspect.java` |
| RateLimitFilter | 分层限流过滤器（黑白名单 → 角色/IP RPM → 429/423） | `qiluo\qiluo-framework\src\main\java\com\qiluo\framework\security\filter\RateLimitFilter.java:36-59` |
| XssFilter | 过滤请求体 HTML/JS 转义，作用于 `/system/*`、`/monitor/*` | `qiluo\qiluo-common\src\main\java\com\qiluo\common\filter\XssFilter.java:22` |
| RefererFilter | 静态资源防盗链，按允许域名校验 Referer | `qiluo\qiluo-framework\src\main\java\com\qiluo\framework\config\FilterConfig.java:58` |
| GlobalExceptionHandler | 全局异常 → AjaxResult 翻译层 | `qiluo\qiluo-framework\src\main\java\com\qiluo\framework\web\exception\GlobalExceptionHandler.java:27` |
| BaseEntity | 全域基类：createBy/createTime/updateBy/remark 等 | `qiluo\qiluo-common\src\main\java\com\qiluo\common\core\domain\BaseEntity.java` |
| DictUtils | 字典缓存工具：sys_dict:{type} 读写 Redis | `qiluo\qiluo-common\src\main\java\com\qiluo\common\utils\DictUtils.java:31-42` |
| RedisCache | RedisTemplate 泛型封装（get/set/delete/expire） | `qiluo\qiluo-common\src\main\java\com\qiluo\common\core\redis\RedisCache.java` |
| FileUploadUtils | 上传校验（类型/大小/文件名编码）与落盘 | `qiluo\qiluo-common\src\main\java\com\qiluo\common\utils\file\FileUploadUtils.java:102-146` |
| presets.ts | 四预设主题（谷歌/极简/极客/小清新）+ 自定义配色组 | `qiluo\qiluo-ui\src\theme\presets.ts:401` |
| --ql-* 运行时注入 | 预设 token 经 applyThemeCssVars 写入 CSS 变量 | `qiluo\qiluo-ui\src\theme\presets.ts:483` |
| 游戏引擎 | 无状态纯函数状态机：initial/legalActions/apply/view/chooseLocal | `qiluo\qiluo-system\src\main\java\com\qiluo\system\game\engine\GameEngine.java:13-40` |
| 规则版本 | gomoku-free-15-v1 / doudizhu-classic-v1 / aeroplane-qiluo-v1 | `qiluo\qiluo-system\src\main\java\com\qiluo\system\game\domain\GameRuleVersions.java:7-14` |
| commandId | 客户端幂等命令 ID，开局/动作/设置均使用 | `qiluo\qiluo-common\src\main\java\com\qiluo\common\game\GameContracts.java:48-69` |
| CAS | `game_match.version` 乐观锁，`casMatch` 更新失败即 409 | `qiluo\qiluo-system\src\main\resources\mapper\game\GameMapper.xml:49` |
| 回合快照 | 每次配置/动作/放弃写 `game_move`，回放按快照重建 | `qiluo\qiluo-system\src\main\java\com\qiluo\system\game\service\MatchStore.java:129` |
| AI 任务租约 | `game_ai_job.lease_until`，过期由 recoverExpired 本地恢复 | `qiluo\qiluo-system\src\main\java\com\qiluo\system\game\service\AiJobService.java:241-251` |
| 本地接管 | 模型失败/额度不足时 `GameEngine.chooseLocal` | `qiluo\qiluo-system\src\main\java\com\qiluo\system\game\service\AiJobService.java:194-201` |
| 候选集合 | 规则生成、最多 64 个、模型只能选 A0..An | `qiluo\qiluo-system\src\main\java\com\qiluo\system\game\service\AiDecisionService.java:136-165` |
| System One | 决策模型专用 `/systemone` 协议，choice/noul/score 三类问题 | `qiluo\qiluo-framework\src\main\java\com\qiluo\framework\game\SystemOneClient.java:27` |
| 模型源站白名单 | 部署级 `game.ai.allowed-origins`，管理页不可改 | `qiluo\qiluo-framework\src\main\java\com\qiluo\framework\game\GameModelSecurity.java:64-79` |
| 游戏凭证掩码 | 管理员回显 `********`，保存时遇掩码保留原值 | `qiluo\qiluo-system\src\main\java\com\qiluo\system\game\service\GameModelServiceImpl.java:75-85` |
| 额度账本 | `game_ai_usage_daily` 预留/结算，管理员不豁免 | `qiluo\qiluo-system\src\main\java\com\qiluo\system\game\service\AiBillingService.java:83-139` |
| 模拟服务 | dev:mock 的本地游戏/模型/监控替身，响应带 simulated | `qiluo\qiluo-ui\src\mocks\service.ts:56` |
| CleanupHandler | 数据清理 SPI：业务模块实现 + @Component 即自动接入 | `qiluo\qiluo-common\src\main\java\com\qiluo\common\core\cleanup\CleanupHandler.java:16` |
| 数据清理定时任务 | @Scheduled 每日 04:00 按保留天数清理 | `qiluo\qiluo-system\src\main\java\com\qiluo\system\cleanup\CleanupSchedule.java:26` |
| 清理策略键 | sys.cleanup.&lt;key&gt; = 保留天数（0 停用），复用 sys_config 热生效 | `qiluo\qiluo-system\src\main\java\com\qiluo\system\service\impl\DataCleanupServiceImpl.java:65-77` |
| 日志三级分文件 | sys-info / sys-debug / sys-error 按级别 LevelFilter 精确过滤 | `qiluo\qiluo-admin\src\main\resources\logback-spring.xml:24` |
| 防堆积滚动策略 | SizeAndTimeBased：按天 + 50MB 分片 + totalSizeCap 总量上限 | `qiluo\qiluo-admin\src\main\resources\logback-spring.xml:29-30` |
| 站点公开配置 | GET /site/config 匿名接口（站点名/标题/注册/验证码开关） | `qiluo\qiluo-admin\src\main\java\com\qiluo\web\controller\system\SysLoginController.java:58-59` |
| 开放注册 | POST /register 匿名 + sys.account.registerEnabled 开关，仅插 sys_user 不挂角色 | `qiluo\qiluo-admin\src\main\java\com\qiluo\web\controller\system\SysRegisterController.java:35-36` |
| 好友/房间邀请 | 3 张表仅存待处理（无 status 列、终态即删）；锁序 `sys_user`→`game_room`→行；有效邀请=WAITING+未满+双方可用+仍好友；上限 200/100/100 | `qiluo\qiluo-common\src\main\java\com\qiluo\common\game\api\FriendService.java:20` |

#### 附录 B 关键文件速查表

| 文件 | 一句话职责 |
| --- | --- |
| `qiluo\qiluo-framework\src\main\java\com\qiluo\framework\config\SecurityConfig.java` | 安全总闸：过滤链、放行名单、BCrypt Bean |
| `qiluo\qiluo-framework\src\main\java\com\qiluo\framework\web\service\TokenService.java` | JWT 签发/解析 + Redis 会话续期 |
| `qiluo\qiluo-framework\src\main\java\com\qiluo\framework\web\service\SysLoginService.java` | 登录编排与验证码 ticket 校验 |
| `qiluo\qiluo-system\src\main\java\com\qiluo\system\service\impl\SysMenuServiceImpl.java` | 菜单树 → 路由树/权限集（608 行） |
| `qiluo\qiluo-system\src\main\java\com\qiluo\system\game\engine\GameEngine.java` | 五款规则引擎的统一抽象 |
| `qiluo\qiluo-system\src\main\java\com\qiluo\system\game\engine\XiangqiEngine.java` | 中国象棋规则、合法着法、棋谱与 AI 策略入口 |
| `qiluo\qiluo-system\src\main\java\com\qiluo\system\game\service\AdventureServiceImpl.java` | 文字冒险独立编排：工坊、行动、正文与放弃 |
| `qiluo\qiluo-system\src\main\java\com\qiluo\system\game\adventure\AdventureScripts.java` | 四套原创三章剧本与私人世界模板 |
| `qiluo\qiluo-system\src\main\java\com\qiluo\system\game\service\GameServiceImpl.java` | 对局应用服务：归属/幂等/CAS/设置/回放 |
| `qiluo\qiluo-system\src\main\java\com\qiluo\system\game\service\AiJobService.java` | AI 任务编排：额度/租约/线程池/恢复 |
| `qiluo\qiluo-system\src\main\java\com\qiluo\system\game\service\AiBillingService.java` | 每用户额度账本与模型调用结算 |
| `qiluo\qiluo-system\src\main\java\com\qiluo\system\game\service\AiDecisionService.java` | 候选生成、模型协作、输出校验 |
| `qiluo\qiluo-framework\src\main\java\com\qiluo\framework\game\GameModelSecurity.java` | 源站白名单、DNS/地址校验、AES-GCM 凭证 |
| `qiluo\qiluo-framework\src\main\java\com\qiluo\framework\game\SafeModelHttp.java` | 单请求传输、总期限、禁重定向/重试、响应上限 |
| `qiluo\qiluo-system\src\main\resources\mapper\game\GameMapper.xml` | 游戏全部 SQL（固定表名、CAS、账本、清理） |
| `qiluo\qiluo-admin\src\main\java\com\qiluo\web\game\infrastructure\GameWebConfiguration.java` | 游戏专用严格 JSON 转换器 |
| `qiluo\qiluo-ui\src\router\index.ts` | 静态路由 + 全局守卫 + 动态路由清理 |
| `qiluo\qiluo-ui\src\stores\permission.ts` | 菜单树一树两用（侧边栏 + 路由） |
| `qiluo\qiluo-ui\src\composables\useGameMatch.ts` | AI 回合串行轮询与动作提交 |
| `qiluo\qiluo-ui\src\views\game\play\index.vue` | 对局页：棋盘、回合设置、全屏、放弃 |
| `qiluo\qiluo-ui\src\views\game\detail\index.vue` | 开局配置：席位/智能体/模式/先手 |
| `qiluo\qiluo-ui\src\views\game\adventure\index.vue` | 冒险工坊：剧本、私人世界与模型开关 |
| `qiluo\qiluo-ui\src\views\game\adventure\play.vue` | 冒险阅读器：正文/行动/状态/只读回顾 |
| `qiluo\qiluo-ui\src\composables\useAdventure.ts` | 冒险串行轮询、正文游标与身份/路由守卫 |
| `qiluo\qiluo-ui\src\mocks\plugin.ts` | dev:mock 的 Vite 截断与场景路由 |
| `qiluo\qiluo-admin\src\main\resources\application.yml` | 全部运行时配置（端口/数据源/Redis/token/验证码/XSS/游戏） |
| `qiluo\qiluo-admin\src\main\resources\logback-spring.xml` | 日志分级与防堆积唯一配置 |
| `qiluo\sql\qiluo.sql` | 唯一完整初始化脚本（33 表：15 `sys_*` + 18 `game_*`，958 行；含全部菜单/授权/配置，严禁已库重跑） |
| `qiluo\sql\game-openapi.yaml` | 游戏接口契约（1815 行、52 条路径、84 个 schema，含八款棋类/文字冒险/联机/好友，不执行） |
| `qiluo\qiluo-system\src\main\java\com\qiluo\system\game\lobby\FriendServiceImpl.java` | 好友/申请/邀请编排：锁序、上限、presence 推断、有效邀请谓词与惰性清理 |
| `qiluo\qiluo-admin\src\main\java\com\qiluo\web\controller\system\game\GameFriendController.java` | 好友与房间邀请 12 端点（读 `game:plaza:list` / 写 `game:match:play`） |

---

## Part 2 — Getting Started

### 项目概览

七洛（qiluo 4.0.0）是一个“轻量管理系统 + AI 游戏”项目。基础系统保留 RBAC 权限、动态菜单路由、操作/登录日志、字典与参数配置、通知公告、文件上传与对象存储、分层限流、数据清理、数据大屏、四主题配色；AI 游戏包含五子棋/斗地主/飞行棋/大富翁/中国象棋五款规则引擎、文字冒险叙事子系统、个人智能体、模型注册表、AI 调用监控与对局回放。

后端 Maven 多模块、包名 `com.qiluo`，统一接口协议（AjaxResult/TableDataInfo/RouterVo）；前端为 `qiluo-ui` 单页应用。当前有 **29 个 REST Controller + 1 个游戏异常 Advice**、**35 个路由页面（39 个 .vue）**、**33 张表**、**21 个 Mapper**。功能入口分系统管理（用户/角色/菜单/字典/参数/公告/文件/存储配置/游戏模型/数据大屏/个人中心）、系统监控（操作日志/登录日志/在线用户/缓存监控/数据清理/访问限流/AI 调用监控/首页概览）、游戏空间（游戏广场/我的智能体/对局记录/联机大厅/排行榜/好友，以及隐藏的游戏详情/游戏对局/冒险工坊/文字冒险/房间）。

功能矩阵：

| 功能域 | 能力 | 入口 |
| --- | --- | --- |
| 认证 | 多形态验证码（滑块/旋转/滑动还原/文字点选可配混用）+ JWT 登录、密码错误锁定、IP 黑名单、自助注册（开关控制） | /login、/register、/captcha/* |
| 授权 | 动态菜单路由、按钮级权限、角色授权；游戏权限独立命名空间 | /getRouters、/system/menu |
| 系统管理 | 用户/角色/菜单/字典/参数/公告 CRUD + Excel 导入导出 + 站点名称/标题动态配置 | /system/* |
| 文件 | 上传下载、存储配置热切换、预签名 URL、按钮级权限 | /system/file、/common/upload |
| 监控 | 操作/登录日志、在线用户强退、缓存查看、数据清理、分层限流管控、AI 调用监控 | /monitor/* |
| 数据大屏 | 近 14 日登录趋势、近 30 日操作类型分布、存储类型分布、用户/角色/公告/在线/库表统计 | /system/screen |
| 个性化 | 四套主题 + 自定义主色/语义色、深浅模式、字号、TagsView、页脚、强制桌面布局 | 顶栏"系统设置" |
| 游戏 | 八款规则引擎、文字冒险、个人智能体、模型/额度/调用监控、回放与策略摘要、续局、联机大厅、排行榜、好友与房间邀请 | /game/*、/game/friends、/system/gameModel、/monitor/gameAi |

### 环境搭建与启动

1. 建库导库：创建 MySQL 库（5.7/8.0 均可）。全新库直接执行唯一的 `qiluo\sql\qiluo.sql`（33 表，原四个增量脚本已合并移除）；`qiluo.sql` 含 DROP，禁止在已有库重跑。
2. 配置环境变量：`QILUO_DB_PASSWORD`、`QILUO_TOKEN_SECRET` 必填；按需设置 `QILUO_DB_URL`、`QILUO_DB_USER`、`QILUO_REDIS_*`、`QILUO_PROFILE`。`application.yml` 默认端口 8080、profile 默认按 `application.yml` 配置（可用 `QILUO_PROFILE` 覆盖）、Redis 默认 localhost:6379。
3. 后端：根目录 `mvn package`（会运行测试），运行 `java -jar qiluo-admin/target/qiluo-admin.jar`，或 IDE 直接启动 `qiluo\qiluo-admin\src\main\java\com\qiluo\QiluoApplication.java`。
4. 前端：`cd qiluo-ui && npm i && npm run dev`，访问 `http://localhost:5173`。纯模拟模式用 `npm run dev:mock`（127.0.0.1，无后端/模型依赖）。
5. 登录验证：使用默认管理员账号 `admin`（初始密码见 README 与 `qiluo.sql` 初始化数据）。首次使用普通玩家请先在角色管理把 `game_player` 分配给用户。

启动成功自检清单：浏览器访问 `http://localhost:8080` 应返回欢迎语（`SysIndexController.java:24`）；前端登录后 F12 网络面板应依次出现 login → getInfo → getRouters 三连请求；Redis 中出现 `login_tokens:{uuid}` 键；访问 `/game/catalog` 应返回四款游戏目录（admin 或具备 `game:plaza:list` 的角色）。

### 快速参考

| 项 | 值 | 出处 |
| --- | --- | --- |
| 后端端口 | 8080 | `qiluo\qiluo-admin\src\main\resources\application.yml:9` |
| 前端端口 | 5173 | `qiluo\qiluo-ui\vite.config.ts:36` |
| 开发代理 | `/dev-api` → `http://localhost:8080`（去前缀） | `qiluo\qiluo-ui\vite.config.ts:38-44` |
| 默认账号 | admin（初始密码见 README） | `qiluo\sql\qiluo.sql` |
| token 配置 | header=Authorization，有效期 30 分钟，滑动续期阈值 20 分钟 | `qiluo\qiluo-admin\src\main\resources\application.yml:74-77` |
| 密码重试锁定 | 5 次错误锁 10 分钟 | `qiluo\qiluo-admin\src\main\resources\application.yml:28-31` |
| 游戏 AI 额度默认 | 1000 次/日、1,000,000 Token/日、30 RPM、并发 1 | `qiluo\sql\qiluo.sql:940` |
| 游戏模型出站默认 | 空白名单（不调用外部模型，本地策略接管） | `qiluo\qiluo-admin\src\main\resources\application.yml:108-116` |
| Redis key 前缀 | login_tokens: / captcha:ticket: / sys_config: / sys_dict: / rate_limit: | `qiluo\qiluo-common\src\main\java\com\qiluo\common\constant\CacheConstants.java:13-48` |

高频接口速查（开发环境统一走 /dev-api 前缀）：

| 接口 | 方法 | 用途 | 定义处 |
| --- | --- | --- | --- |
| /login | POST | 登录换取 token | `qiluo\qiluo-admin\src\main\java\com\qiluo\web\controller\system\SysLoginController.java:77` |
| /getInfo | GET | 用户信息 + 角色 + 权限 | `...\SysLoginController.java:93` |
| /getRouters | GET | 动态菜单树 | `...\SysLoginController.java:121` |
| /site/config | GET | 站点公开配置（匿名） | `...\SysLoginController.java:58-59` |
| /register | POST | 自助注册（匿名，开关控制） | `qiluo\qiluo-admin\src\main\java\com\qiluo\web\controller\system\SysRegisterController.java:35-36` |
| /captcha/generate、/captcha/check | GET/POST | 多形态验证码两段式 | `...\CaptchaController.java:106`、:130 |
| /captcha/verify | POST | 限流验证码校验并授予信任期 | `...\CaptchaController.java:179` |
| /system/user/list | GET | 用户分页 | `...\SysUserController.java:51` |
| /common/upload | POST | 通用上传（需 system:file:upload） | `...\CommonController.java:76-77` |
| /dashboard/home、/dashboard/notices | GET | 首页概览 / 公告 | `...\DashboardController.java:39`、:48 |
| /dashboard/screen | GET | 数据大屏统计（需 system:screen:list） | `...\DashboardController.java:78-79` |
| /monitor/cleanup/tables、/targets | GET | 库表体量 / 清理目标 | `...\SysCleanupController.java:38`、:48 |
| /monitor/cleanup/run | POST | 立即执行清理 | `...\SysCleanupController.java:70` |
| /monitor/ratelimit/config | GET/PUT | 限流配置 | `...\SysRateLimitController.java:43`、:56 |
| /game/catalog | GET | 六项游戏目录（五棋类 + 文字冒险） | `...\GameController.java:28` |
| /game/models | GET | 玩家可见模型（脱敏） | `...\GameController.java:38` |
| /game/agents | GET/POST/PUT | 个人智能体 | `...\GameController.java:42`、:46、:52 |
| /game/matches | GET/POST | 对局列表/开局 | `...\GameController.java:65`、:69 |
| /game/matches/{id}/actions | POST | 提交玩家动作 | `...\GameController.java:88` |
| /game/matches/{id}/ai-turns | POST | 请求 AI 回合（人类回合须先开启托管） | `...\GameController.java:94` |
| /game/matches/{id}/autopilot | POST | 局内 AI 托管开关（版本中性） | `...\GameController.java:100` |
| /game/matches/{id}/updates | GET | 只读同步（不触发付费） | `...\GameController.java:81` |
| /game/adventures | POST | 创建私人冒险（严格 DTO，独立编排） | `...\AdventureController.java:47` |
| /game/adventures/{id}/actions | POST | 提交选项或 ≤300 字行动意图 | `...\AdventureController.java:65` |
| /game/adventures/{id}/content | GET | 按 seq 游标读取已保存正文，不重新生成 | `...\AdventureController.java:77` |
| /game/matches/{id}/replay | GET | 结束后回放 | `...\GameController.java:118` |
| /game/friends（/summary、/search、/requests、/{friendId}） | GET/POST/DELETE | 好友总览/红点/搜索/申请同意拒绝撤回/删除 | `...\system\game\GameFriendController.java:35`（:41、:47、:53、:59、:65、:71、:77） |
| /game/rooms/{roomId}/invites、/game/friends/invites/{roomId}/accept\|reject | POST/DELETE | 房间邀请发送/撤回/接受（返回 RoomView）/拒绝 | `...\system\game\GameFriendController.java:83`（:89、:95、:101） |
| /system/gameModel | GET/POST/PUT | 模型注册表（管理员） | `...\GameModelController.java:33`、:39、:45 |
| /system/gameModel/{id}/test | POST | 固定样例连通性测试 | `...\GameModelController.java:58` |
| /monitor/gameAi/calls、/quota | GET/PUT | 调用监控/额度 | `...\GameAiMonitorController.java:19`、:23、:27 |

### 开发工作流

以“新增一个普通管理功能”为例（前后端贯通的最小闭环）：

1. **后端接口**：在 `qiluo-admin` 新建 Controller，类上 `@RequestMapping("/biz/xxx")`，方法上 `@PreAuthorize("@ss.hasPermi('biz:xxx:list')")` + `@Log(title=..., businessType=...)`，参照 `...\SysFileController.java:41`；列表接口用 `startPage(); getDataTable(list)` 分页三件套。
2. **业务与持久层**：domain 继承 `BaseEntity`，Mapper 接口 + XML 放入 `qiluo-system`（目录约定 `qiluo\qiluo-system\src\main\resources\mapper\system\`），Service 接口 + impl 参照 `SysFileServiceImpl`。
3. **前端接口封装**：在 `qiluo\qiluo-ui\src\api\system.ts`（或新模块）追加函数，走统一 `request.ts` 实例。
4. **前端页面**：新建 `qiluo\qiluo-ui\src\views\biz\xxx\index.vue`；无需注册路由——`import.meta.glob('@/views/**/*.vue')` 会自动收录（`stores/permission.ts:13`）。
5. **配菜单**：系统管理 → 菜单管理新增目录/菜单，组件路径填 `biz/xxx/index`，权限字符与后端一致；给角色勾选授权后重新登录即可见。
6. **按钮级权限**：页面内用 `v-hasPermi="['biz:xxx:add']"` 控制操作按钮显隐。

以“新增一款游戏”为例，见 Part 3.4.3 与 7.6：实现 `GameEngine`、注册 `GameEngines`、补规则版本/目录/前端类型与菜单、补引擎不变量测试；不要改 `GameServiceImpl` 的通用编排。

后端样板（分页基类方法见 `BaseController`）：

```java
@RestController
@RequestMapping("/biz/order")
public class BizOrderController extends BaseController {
    @PreAuthorize("@ss.hasPermi('biz:order:list')")
    @GetMapping("/list")
    public TableDataInfo list(BizOrder query) {
        startPage();
        return getDataTable(service.selectList(query));
    }

    @PreAuthorize("@ss.hasPermi('biz:order:add')")
    @Log(title = "订单管理", businessType = BusinessType.INSERT)
    @PostMapping
    public AjaxResult add(@RequestBody BizOrder entity) {
        return toAjax(service.insert(entity));
    }
}
```

前端接口样板：

```typescript
import request from '@/utils/request'

export function listOrder(query?: object) {
  return request({ url: '/biz/order/list', method: 'get', params: query })
}
export function addOrder(data: object) {
  return request({ url: '/biz/order', method: 'post', data })
}
```

---

## Part 3 — Deep Dive

### 1. 系统架构

#### 1.1 表现层：qiluo-ui

Vue 3.5 + TypeScript + Naive UI + Pinia，`main.ts` 仅负责创建应用、注册 pinia/router、挂载。构建侧三件套（`qiluo\qiluo-ui\vite.config.ts:15-29`）：AutoImport（vue/vue-router/pinia API 免 import）、Components + NaiveUiResolver（组件按需注册）、manualChunks 将 echarts/naive-ui 独立分包（:45-62）。请求层：axios 实例封装 token 注入与 401 登出（`src\utils\request.ts`）；游戏请求另起独立实例（`src\api\game.ts:7-36`），不套全局重试/限流重试。枚举/编码常量统一在 `src\constants\common.ts`。多主题配色在 `src\theme\presets.ts`（四预设 + 自定义主色/语义色，token 运行时注入 `--ql-*` CSS 变量，顶栏“系统设置”切换）。

页面规模：35 个路由页（39 个 `.vue`，含 4 个页面内子组件）。主要页面：

- 静态/布局：dashboard、login、register、error/404、redirect、system/user/profile。
- 系统管理：user、role、menu、dict、config、notice、file、oss、gameModel、screen。
- 系统监控：operlog、logininfor、online、cache/index（+ cache/list）、cleanup、ratelimit、gameAi。
- 游戏空间：game/plaza、game/agents、game/history、game/detail（隐藏）、game/play（隐藏）、game/lobby、game/leaderboard、game/room（隐藏）、game/adventure/index（隐藏）、game/adventure/play（隐藏）、game/friends。

布局为侧边栏 + 顶栏搜索（`HeaderSearch.vue`）+ TagsView（`components/TagsBar.vue`）+ 主内容区 + 页脚（`components/AppFooter.vue`）+ 设置面板（`components/SettingsPanel.vue`）。TagsView 用 sessionStorage 持久化，`/redirect` 中转刷新；设置面板含主题预设/自定义色、字号、侧边栏深色、页脚、动态标题、强制桌面布局。`App.vue` 同时负责站点配置拉取、`data-size`/`is-mobile`/`force-desktop` 与 `--ql-*` 注入。

游戏视觉：`src/styles/game.scss`（345 行）+ 14 个游戏Vue组件；大富翁另用 `Monopoly.scss`、SVG城市/图标/地契/交易组件及规则展示工具。对局页支持全屏/沉浸、减少动画、移动端路线视图与折叠侧栏。

#### 1.2 接口层：qiluo-admin（29 个 REST Controller + 1 个 Advice）

| 控制器 | 基础映射 | 定义行 | 职责 |
| --- | --- | --- | --- |
| SysUserController | /system/user | `...\system\SysUserController.java:38` | 用户 CRUD/重置密码/状态/授权/导入导出 |
| SysRoleController | /system/role | `...\system\SysRoleController.java:38` | 角色与菜单授权 |
| SysMenuController | /system/menu | `...\system\SysMenuController.java:30` | 菜单树管理、下拉 TreeSelect |
| SysDictTypeController | /system/dict/type | `...\system\SysDictTypeController.java:31` | 字典类型（含缓存刷新） |
| SysDictDataController | /system/dict/data | `...\system\SysDictDataController.java:34` | 字典数据 |
| SysConfigController | /system/config | `...\system\SysConfigController.java:31` | 系统参数（Redis 缓存） |
| SysNoticeController | /system/notice | `...\system\SysNoticeController.java:29` | 公告 CRUD（Markdown） |
| SysFileController | /system/file | `...\system\SysFileController.java:40` | 文件列表/详情/删除/URL 签发 |
| SysOssConfigController | /system/oss/config | `...\system\SysOssConfigController.java:32` | 存储配置与默认切换 |
| SysProfileController | /system/user/profile | `...\system\SysProfileController.java:42` | 个人中心/改密/头像 |
| SysRegisterController | /register | `...\system\SysRegisterController.java:20` | 自助注册（匿名，注册开关校验） |
| SysLoginController | /login、/getInfo、/getRouters、/site/config | `...\system\SysLoginController.java:36`（:59、:77、:93、:121） | 登录/用户信息/动态路由/站点配置 |
| SysCleanupController | /monitor/cleanup | `...\monitor\SysCleanupController.java:28` | 库表体量/清理策略/立即清理 |
| SysOperlogController | /monitor/operlog | `...\monitor\SysOperlogController.java:28` | 操作日志查询/删除/清空 |
| SysLogininforController | /monitor/logininfor | `...\monitor\SysLogininforController.java:29` | 登录日志 |
| SysUserOnlineController | /monitor/online | `...\monitor\SysUserOnlineController.java:32` | 在线用户（扫 login_tokens:*） |
| CacheController | /monitor/cache | `...\monitor\CacheController.java:32` | 缓存信息/键值查看 |
| DashboardController | /dashboard | `...\monitor\DashboardController.java:24` | 首页概览/公告/数据大屏 |
| SysRateLimitController | /monitor/ratelimit | `...\monitor\SysRateLimitController.java:30` | 限流配置/封禁/限流日志 |
| CaptchaController | /captcha/* | `...\common\CaptchaController.java:45`（:106、:130、:179） | 多形态验证码生成/校验/限流验证 |
| CommonController | /common | `...\common\CommonController.java:31`（:47、:77、:142） | 通用上传/下载 |
| SysIndexController | / | `...\system\SysIndexController.java:14` | 欢迎语 |
| GameController | /game | `...\system\game\GameController.java:19` | 目录/智能体/对局/动作/AI 回合/设置/放弃/回放 |
| GameLobbyController | /game | `...\system\game\GameLobbyController.java:29`（:38、:47、:53、:59、:66、:74、:80、:86、:92、:98、:104、:111、:117） | 联机大厅房间列表/我的上下文/建房/加入/房间详情/准备/AI 补位/离开/开局/取消开局/匹配入队/心跳/取消 |
| GameSocialController | /game | `...\system\game\GameSocialController.java:20`（:29、:39、:52、:58） | 排行榜 / 对局历史 / 我的统计 / 进行中会话 |
| GameFriendController | /game | `...\system\game\GameFriendController.java:28`（:35、:41、:47、:53、:59、:65、:71、:77、:83、:89、:95、:101） | 好友总览/红点摘要/玩家搜索/申请同意拒绝撤回/删除好友/房间邀请发送撤回接受拒绝 |
| GameModelController | /system/gameModel | `...\system\game\GameModelController.java:26` | 管理员模型注册表与测试 |
| GameAiMonitorController | /monitor/gameAi | `...\system\game\GameAiMonitorController.java:14` | 调用账单/额度 |
| GameExceptionAdvice | （局部 Advice） | `...\system\game\GameExceptionAdvice.java:19` | 游戏错误码、参数错误、权限、500 脱敏 |

游戏控制器不写 `@Log`：模型请求可能含凭证，玩法动作也不应进入操作日志；审计信息由 `game_move`（玩法）与 `game_ai_call`（计费）承担。

#### 1.3 业务层：qiluo-system

系统业务：**15 个 Service 接口 + 15 个实现**（Dashboard/DataCleanup/SysConfig/SysDictData/SysDictType/SysFile/SysLogininfor/SysMenu/SysNotice/SysOperLog/SysOssConfig/SysRateLimitLog/SysRole/SysUserOnline/SysUser），**17 个系统 Mapper 接口 + 17 个 XML**。规模参考：`SysUserServiceImpl`（472 行）、`SysMenuServiceImpl`（608 行）、`SysRoleServiceImpl`（353 行）、`SysConfigServiceImpl`（229 行）、`DashboardServiceImpl`（142 行，首页概览 + 大屏统计）。MapperXML 集中在 `qiluo\qiluo-system\src\main\resources\mapper\system\`，由 `application.yml` 的 `mapperLocations: classpath*:mapper/**/*Mapper.xml` 扫描（`application.yml:89-92`）。

游戏业务：**规则引擎 8 个 + 对局/叙事编排 + 联机大厅与社交/好友服务**，Mapper 接口/XML 为 `GameMapper`（对局/动作/任务/账单）、`LobbyMapper`（房间/队列/排行/历史/会话）、`MatchPlayerMapper`（参与者/统计/流水）、`FriendMapper`（好友/申请/邀请/失效邀请清理，33 条语句）四组：

| 类 | 职责 |
| --- | --- |
| `GameServiceImpl`（776 行） | 对局应用服务：归属（owner 或参与者）、幂等命令、CAS、开局/动作/托管/设置/放弃/回放、多人 `ai-turns` 服务端本地代走 |
| `MatchStore`（545 行） | 权威快照、按请求者席位投影（`arena/mySeat/turnAutomated/turnDeadline/turnRemainingMs/timeoutCount/hostedSteps`）、快照事件、回放 |
| `AiJobService` / `AiBillingService` / `AiDecisionService` | 单模型任务：租约、额度预留/结算、候选校验与本地接管（多人局不创建任务） |
| `GameModelServiceImpl` | 模型注册表、管理员投影、任务配置快照、测试、额度 |
| `RoomService`（638 行） | 房间创建/加入/准备/离开/房主转移/AI 补位/开局/取消倒计时；6 位房号与一人一房唯一键 |
| `MatchmakingService`（278 行） | 即到即配 + 积分最近优先、锚点/候选、出队、取消、配对后建房 |
| `MatchSettlement`（441 行） | 终局单一入口：参与者结果、`game_player_stats`、`game_rating_log`、房间删除、幂等与锁序 |
| `RatingCalculator` / `RatingRules` | 成对 Elo `elo-pair-k32-v1`：K=32/S=400/R0=1200/R_MIN=100，整数零和与下限托底 |
| `LeaderboardServiceImpl` / `HistoryService` | 天梯/人机榜、我的名次、历史摘要分页、统计桶 |
| `LobbySessionService` / `MatchSessionService` | `/game/sessions`、`/game/lobby/me`、Redis 在场与房间墓碑 |
| `MatchExpiryService` / `LobbySweeper` | 过期对局惰性收尾与 5 分钟巡检；房间/队列 30 秒巡检 |
| `FriendServiceImpl` | 好友/申请/房间邀请编排：user→room→行锁序、上限 200/100/100、presence 批量推断、有效邀请谓词与提交后抛清理 |
| `GomokuEngine` / `DoudizhuEngine` / `AeroplaneEngine` | 原三款纯规则状态机 |
| `MonopolyEngine` | 大富翁动作与投影入口，拆分为 Data/Economy/Flow/Cards/Policy 五个支撑类 |
| `XiangqiEngine` / `GoEngine` / `CheckersEngine` / `WerewolfEngine` | 象棋、围棋、跳棋、狼人杀规则引擎 |
| `DoudizhuCards` | 斗地主牌型识别、比较、出牌生成与难度估计 |

`GameMapper.xml` 所有 SQL 固定表名、绑定参数；关键约束：`uk_match_command`、`uk_move_seq`、`uk_move_command`、`uk_job_turn`、`UPDATE ... WHERE version=#{version}`、账本 `calls+#{calls} >= 0`。`touchMatch` 是唯一的版本中性写入（只改 `payload`，不递增 version、不改 `update_time`），专供托管开关使用。联机侧 `LobbyMapper.xml` 45 条语句、`MatchPlayerMapper.xml` 17 条语句、`FriendMapper.xml` 33 条语句，全部 `#{}` 绑定、禁用 `NOW()`/`CURRENT_DATE`（游戏 Mapper 时间由服务层按 UTC 传入）。

#### 1.4 基础设施层：qiluo-framework + qiluo-common

framework 侧：安全过滤链与 JWT、登录/注册服务、多形态验证码资源、AOP（LogAspect/RateLimiterAspect）、分层限流（RateLimitFilter/RateLimitService）、对象存储（OssFactory/LocalStorageClient/S3StorageClient）、Redis 序列化、线程池与异步管理。游戏侧：

- `GameAiConfiguration`（45 行）：`Clock.systemUTC()`、5 秒 `TransactionTemplate`、独立 `gameAiExecutor`（有界队列、AbortPolicy、daemon 线程）。
- `GameModelGateway`（40 行）：按 `kind` 路由 TEXT → LangChain4j，DECISION → System One；每次调用新建 `SafeModelHttp` 观察 `sent` 与 usage。
- `SafeModelHttp`（190 行）：单请求、单调时钟总期限、DNS 固定、禁重定向/重试/Cookie、1MB 响应上限、连接期再次校验期限。
- `LangChainTextClient`（146 行）：OpenAI-Compatible Chat Completions，`maxRetries(0)`、关闭日志、`returnThinking(false)`、结构化输出 JSON_SCHEMA/JSON_OBJECT/TEXT、只取最终内容。
- `SystemOneClient`（134 行）：独立 `/systemone` 协议，choice/noul/score 三类问题，校验概率分布与请求预算。
- `GameModelSecurity`（194 行）：部署级源站白名单、私网/元数据地址拒绝、AES-GCM 凭证封装/解析。

common 侧：统一响应、常量、异常、注解（@Log/@RateLimiter/@Anonymous/@Excel）、工具类、`CleanupHandler` SPI、XSS/Referer/Repeatable 过滤器；`common.game` 放 `GameContracts`（231 行）、`GameException`（错误码 409/4601/4602/4603）、`GameService`/`GameModelService`/`LobbyService`/`FriendService` 等 API、`LobbyContracts`（含 `FriendTarget` 与好友枚举/上限常量）、`ModelGateway`/`ModelSecurity` SPI。

### 2. 认证与安全子系统

#### 2.1 SecurityFilterChain 拓扑

`SecurityConfig.filterChain`（`qiluo\qiluo-framework\src\main\java\com\qiluo\framework\config\SecurityConfig.java:93-128`）：禁 CSRF（无 session）、无状态会话策略（:105）、认证失败交 `AuthenticationEntryPointImpl` 返回 401 JSON、`@Anonymous` 注解白名单（`PermitAllUrlProperties`）+ `/login`、`/captcha/generate`、`/captcha/check` 及静态资源（`/`、`/*.html`、`/**.css`、`/**.js`、`/profile/**`），其余全部 authenticated。过滤器顺序：CORS → JwtAuthenticationTokenFilter（UsernamePasswordAuthenticationFilter 之前）→ RateLimitFilter（JWT 之后，:121）→ Logout 处理器。`@Anonymous` 已实际启用：`/site/config` 与 `/register` 依赖它；新增匿名接口优先用注解，不要改硬编码白名单。

#### 2.2 JwtAuthenticationTokenFilter 与 TokenService

每请求流程：过滤器从 Header（`Authorization`，Bearer 前缀剥离）取 JWT → HS512 验签（`TokenService.java:178-182`）→ 取 `login_user_key` 声明中的 uuid → 读 Redis `login_tokens:{uuid}` 得到 `LoginUser` → `verifyToken` 滑动续期（剩余 <20 分钟则重置 30 分钟，:133-141）→ 构造 `UsernamePasswordAuthenticationToken` 塞入 SecurityContext。`createToken`（:114-125）在登录成功后调用：生成 uuid 写入 Redis 并以 HS512 签出 JWT。**JWT 因此只是“Redis 会话的取件码”**——踢人、改权限、强制下线都只需操作 Redis。

#### 2.3 登录编排与两段式多形态验证码

`SysLoginService.login`（`...\SysLoginService.java:65-102`）：validateCaptcha → loginPreCheck（空值/长度/IP 黑名单，:144-169）→ `AuthenticationManager.authenticate`（触发 `UserDetailsServiceImpl` 加载用户与权限）→ 异步记录登录日志（`AsyncFactory.recordLogininfor`）→ createToken。验证码为两段式，类型可配：

1. `GET /captcha/generate` 按配置生成验证码并返回 `captcha: ImageCaptchaVO`（含 base64 背景、`type`）与 secretKey（`CaptchaController.java:106`，类型由 `resolveCaptchaType` :81 读 `sys_config` 的 `sys.account.captchaTypes`：单值固定、逗号分隔随机混用、缺省/非法回落 SLIDER；支持 SLIDER/ROTATE/CONCAT/WORD_IMAGE_CLICK，check 按生成时存储的类型自动分发）。背景图 bg1~bg6 由 `CaptchaResourceConfiguration` 注册，点选字体 `classpath:META-INF/fonts/SIMSUN.TTC`；前端 `src\utils\captcha\CaptchaPanel.vue` 按 `captcha.type` 分发拖拽三变体/文字点选。
2. `POST /captcha/check` 用行为轨迹 `ImageCaptchaTrack` 匹配（拖拽类比位移百分比，点选类比 click 点序），通过后签发一次性 ticket（uuid→ticket 写 Redis，2 分钟过期，:162-167）。
3. 登录时 `validateCaptcha` 用 **GETDEL Lua 脚本原子取删 ticket**（`SysLoginService.java:112-133`）——同一凭证无法重放第二次。
4. 限流 429 时前端弹出 `RateLimitCaptchaModal`，通过 `POST /captcha/verify`（`CaptchaController.java:179`）消费 ticket，对当前 IP/用户授予信任期后重试原请求。

#### 2.4 密码重试锁定

`SysPasswordService.validate`（`...\SysPasswordService.java:44-72`）：以 `pwd_err_cnt:{username}` 计数，达上限（5 次/10 分钟，`application.yml:28-31`）抛锁定异常；BCrypt 比对（:74-77），成功即清计数。计数器通过 `AuthenticationContextHolder` 在认证链中传递。

#### 2.5 方法级鉴权

`@EnableMethodSecurity` 开启后（`SecurityConfig.java:28`），Controller 方法上的 `@PreAuthorize("@ss.hasPermi('system:user:list')")` 由 Spring 调用 `@Service("ss")` 的 `PermissionService`（:19）：`hasPermi` 从 SecurityContext 取 `LoginUser.permissions` 集合比对（:27-39），`*:*:*` 为超管通配；角色维度 `@ss.hasRole` 同理。前端权限集来自 `/getInfo`，由 `SysPermissionService` 从角色与菜单表聚合。

#### 2.6 纵深防御：过滤器与切面

- **XSS**：XssFilter 注册于 `/system/*`、`/monitor/*`，包装请求做 HTML 转义（`qiluo\qiluo-common\src\main\java\com\qiluo\common\filter\XssFilter.java:22`；开关与范围 `application.yml:103-106`）。**`/game/*` 不在 XSS 过滤范围**：游戏请求走严格 DTO + 白名单投影，不接受 HTML/富文本；若未来给游戏加自由文本，必须先把该路径纳入 XSS 或做前端消毒。
- **防盗链**：RefererFilter 仅作用于 `/profile/**` 静态资源，按白名单域名校验（`FilterConfig.java:58`、配置 `application.yml:99-101`；默认 `referer.enabled: false`）。
- **防重复提交**：旧版 RepeatSubmitInterceptor/SameUrlDataInterceptor 已不存在；游戏侧用 `commandId` 幂等。
- **注解限流**：@RateLimiter（如登录接口）经 Redis Lua 固定窗口计数，超限抛 ServiceException。
- **分层限流**：RateLimitFilter 注册于 JWT 过滤器之后，判定顺序为 **IP 白名单（命中跳过全部）→ IP 黑名单（423）→ 用户 scope（角色 RPM 最大值，超管跳过用户维度）与 IP scope（含匿名）各一次 Lua 原子裁决**。黑白名单均为分号分隔、支持 `*` 通配（`IpUtils.isMatchedIp`）；验证码线与封禁线按 RPM 百分比配置。达到验证线返回 429 → 前端全局验证码（`RateLimitCaptchaModal`）→ `POST /captcha/verify` 授予信任期后自动重试；达到封禁线 IP 与用户一并写入 `rate_limit:ban:*`（423，到期自动恢复）。事件经 AsyncManager 异步落库 `sys_rate_limit_log`，清理键 `sys.cleanup.rateLimitLog`。配置存 `sys.ratelimit.*`（sys_config 旁路缓存 + 进程内 30 秒快照），管控页在 **配置中心/访问限流**（菜单 2026/2023，按钮 2024/2025/2027）。
- **操作日志**：@Log 切面异步落 `sys_oper_log`（`LogAspect.java:42`，258 行，含异常与耗时）；游戏控制器刻意不加。
- **可重复读流**：RepeatableFilter 包装 body 供拦截器二次读取（`FilterConfig.java:73`）。
- **游戏出站安全**：见 4.3.6；源站白名单、DNS 固定、私网/元数据拒绝、AES-GCM 凭证、无重试/无流式、日志关闭。

### 3. 动态路由与前端权限

#### 3.1 路由守卫

`router.beforeEach`（`qiluo\qiluo-ui\src\router\index.ts:75-119`）四种分支：有 token 去 /login → 弹回首页；有 token 但 `infoLoaded=false` → `getInfo` + `generateRoutes` + 逐条 `addRoute`，404 兜底最后注册（防吞动态路由，:97-101），再 `{ ...to, replace: true }` 重解析；初始化失败 → 登出回登录页；无 token → 白名单（`/login`、`/register`，:67）外全部带 redirect 跳登录。登出清理：`resetRouter` 按 name 逐一 `removeRoute`（:122-129），`dynamicRouteNames` 登记表保证幂等，防止切换账号后旧用户页面越权可见。

#### 3.2 permission store：一树两用

`usePermissionStore`（`qiluo\qiluo-ui\src\stores\permission.ts:111-134`）刻意不做传统三重深拷贝：`getRouters` 返回的菜单树原样存入 `sidebarMenus` 供侧边栏渲染，另由 `filterAsyncRouter` 单次递归映射为路由数组（:28-98）。视图解析依赖 `import.meta.glob('@/views/**/*.vue')` 懒加载注册表（:13），后端 `component: 'system/user/index'` 直接映射到 `/src/views/system/user/index.vue`。特殊规则：

- `Layout`/`ParentView` 是布局层协议名，不查视图注册表；`ParentView` 中间层在注册路由时拍平（路径前缀化后上提），但 `sidebarMenus` 原树不动。
- 外链菜单（`http(s)://`）不注册路由，仅侧边栏 `<a target="_blank">` 渲染。
- 隐藏菜单（`hidden`）仍注册路由，只是不渲染侧边栏；游戏详情/对局页即依赖此规则。
- `withHomeMenu` 在侧边栏头部补 `/dashboard`（后端菜单树通常不含它，:105-109）。

一条菜单行到路由对象的转换示例（用户管理菜单）：

| sys_menu 列 | 值 | 落到路由对象的字段 |
| --- | --- | --- |
| menu_name | 用户管理 | meta.title |
| path | user | path（父目录 system 下拼为 /system/user） |
| component | system/user/index | component → /src/views/system/user/index.vue 懒加载函数 |
| perms | system:user:list | 不进路由，进权限集（v-hasPermi 与 @ss.hasPermi 共用） |
| visible | 0 显示 / 1 隐藏 | hidden（隐藏项仍注册路由，仅菜单不渲染） |

#### 3.3 user store 与指令

`useUserStore`（`qiluo\qiluo-ui\src\stores\user.ts:7-63`）：token 持久化于 cookie（`utils/auth.ts`），`getInfo` 平铺取回 user/roles/permissions（:28-38），`infoLoaded` 标记初始化；`logOut`/`resetToken` 通知后端 + 本地清理 + `resetRouter`（:41-60）。字典由独立 `useDictStore` 缓存。页面级按钮权限用 `v-hasPermi`/`v-hasRole` 指令——无权限直接移除 DOM 元素。

#### 3.4 布局、搜索、TagsView 与设置

`layout\index.vue` 的 `toMenuOptions`（:106-139）把 sidebarMenus 转 NMenu options：跳过 hidden、相对路径拼完整路径、外链渲染 `<a target="_blank">`、图标经 `menu-icon.ts` 的 `ICON_MAP`（22 项，未登记值回落 AppsOutline）；选中态与路由同步。`HeaderSearch.vue`（96 行）拍平菜单为自动完成搜索；`TagsBar.vue`（335 行）渲染 visitedViews + 左右滚动 + 右键批量关闭 + 通过 `/redirect` 刷新；`SettingsPanel.vue`（299 行）提供主题预设/自定义色、字号、侧边栏深色、页脚、动态标题、强制桌面布局。`App.vue` 把设置映射为 Naive UI `themeOverrides`、`data-size`、`is-mobile`、`force-desktop` 与 `--ql-*` 变量。

### 4. 业务模块手册

#### 4.1 系统管理

- **用户**（`SysUserServiceImpl` 472 行）：分页/筛选、新增改密（BCrypt）、角色勾选（user_role 批量维护）、状态与删除（del_flag 逻辑删）、Excel 导入导出（`@Excel` + `ExcelUtil`）、个人中心改密走 `SysProfileController`。主要端点：`GET /system/user/list`、`GET /system/user/{id}`、`POST/PUT/DELETE`、`PUT /system/user/resetPwd`、`PUT /system/user/changeStatus`、`GET/PUT /system/user/authRole`。
- **角色**（`SysRoleServiceImpl` 353 行）：role_key 权限字符、菜单授权（role_menu 批量）、`menuCheckStrictly` 父子关联、数据编辑校验（防改 admin 角色）。
- **菜单**（`SysMenuServiceImpl` 608 行）：M/C/F 三型节点树；`selectMenuTreeByUserId`（:137）按角色过滤可见菜单，`buildMenus`（:171）转换成 RouterVo（目录补 Layout、组件路径映射、权限字符聚合），权限集合 `selectMenuPermsByUserId`（:95）供登录下发。
- **字典**：类型与数据联动，改类型名同步刷 `sys_dict:` 缓存（`DictUtils.java`）；前端 `useDictStore` 懒加载缓存字典项。
- **参数**（`SysConfigServiceImpl` 229 行）：`sys_config:{key}` Redis 旁路缓存；验证码开关/类型、注册开关、站点名/标题、IP 黑名单、限流、清理、游戏额度都存这里。
- **公告**：`SysNoticeServiceImpl` + `sys_notice_read`；首页 `/dashboard/notices` 登录即可访问，Markdown 前端 marked + DOMPurify。
- **文件与存储**：见 5；**个人中心**：`/system/user/profile` 资料/改密/头像。
- **数据大屏**：`/dashboard/screen`（需 `system:screen:list`），`DashboardServiceImpl.getScreenStats` 聚合近 14 日登录、近 30 日操作类型、在线数、文件、用户/角色/公告、库表体量；前端 `views/system/screen/index.vue`（386 行）ECharts 图表随主题联动。

#### 4.2 系统监控

- **操作日志**：`@Log` 切面 → AsyncManager 异步写 `sys_oper_log`；查询页支持筛选与导出。
- **登录日志**：登录/登出成功失败全量记录（`AsyncFactory.recordLogininfor`），`sys_logininfor` 表。
- **在线用户**：扫描 Redis `login_tokens:*` 过期时间倒序，支持强退（删 key 即踢下线）。
- **缓存监控**：Redis 信息 + 按前缀分组查看键值。
- **数据清理**：`SysCleanupMapper` 直查 `information_schema.tables` 展示全库表行数（InnoDB 估算）/数据/索引/总大小；下半区是 `CleanupHandler` SPI 收集的目标，每目标可改保留天数（`sys.cleanup.<key>`，0 停用）并立即执行；`CleanupSchedule` 每日 04:00 自动清理。
- **访问限流**：配置中心/访问限流页（`views/monitor/ratelimit/index.vue`，507 行）三页签（限流配置/活跃封禁/限流日志），支持角色 RPM、IP 黑白名单、验证码/封禁阈值、手动解禁、日志清空。
- **AI 调用监控**：`views/monitor/gameAi/index.vue`（118 行）展示调用记录（用户/模型/请求编号/任务编号/配置版本/状态/是否实际发起/计量来源/Token/耗时/供应商），并提供每用户额度编辑；估算 Token 与已确认 usage 分开展示，模拟记录单独标记。
- **首页概览**：`views/dashboard/index.vue`（523 行）欢迎横幅 + 公告（含已读跟踪）+ 文件存储概览；敏感统计已移到数据大屏。

#### 4.3 AI 游戏子系统

##### 4.3.1 入口、菜单与权限

游戏菜单由 `qiluo\sql\qiluo.sql:859-927` 初始化（自增 ID）：

- 顶级目录「游戏空间」`path=game`，子菜单：游戏广场 `plaza`（`game:plaza:list`）、我的智能体 `agents`（`game:agent:list`）、对局记录 `history`（`game:match:query`）、游戏详情 `detail/:gameType`（隐藏，`game:match:play`）、游戏对局 `play/:id`（隐藏，`game:match:play`）。
- 智能体按钮：新增/修改/删除（`game:agent:add|edit|remove`）。
- 系统管理 → 游戏模型（`system:gameModel:list`，按钮 `add|edit|remove|test`）；系统监控 → AI 调用监控（`monitor:gameAi:list`，按钮 `edit`）。
- `game_player` 角色：由 `qiluo.sql` 创建（`role_key=game_player`），只授予游戏空间菜单；**不自动分配给任何用户**，也不含模型管理/AI 监控。管理员按角色管理显式授权。
- 冒险路由由 `qiluo.sql:873-874` 初始化（隐藏页）：`adventure/create`（冒险工坊，`game:match:play`）与 `adventure/play/:id`（文字冒险，`game:match:play`），授予 `game_player`。
- 联机路由由 `qiluo.sql:875-877` 初始化：联机大厅 `lobby`（`game/lobby/index`、`game:plaza:list`、可见）、排行榜 `leaderboard`（`game/leaderboard/index`、`game:plaza:list`、可见）、房间 `room/:id`（`game/room/index`、`game:match:play`、隐藏）；`qiluo.sql:928-935` 给 `game_player` 授权整棵游戏空间子树。**不新增权限字符**。
- 好友路由由 `qiluo.sql:878` 初始化：好友 `friends`（`game/friends/index`、`GameFriends`、`game:plaza:list`、图标 `peoples`、`order_num=11`、可见），并授权 `game_player`（`qiluo.sql:928-935`）；同样不新增权限字符。
- 前端视图：`views/game/plaza`、`agents`、`history`、`detail`、`play`、`lobby`、`room`、`leaderboard`、`friends`、`adventure/index`、`adventure/play`；`BoardStage.vue` 按 `state.type` 分发棋盘；`cardHints.ts` 只做本地提示，提交仍由服务端校验。冒险不使用 `BoardStage`。房间邀请弹窗为 `components/game/RoomInviteDialog.vue`。

##### 4.3.2 对局生命周期与持久化

- **开局**：`GameServiceImpl.create`（:245）以 `commandId` 查重；校验 AI 席位数量（五子棋 1、斗地主 2、飞行棋/大富翁 1–3）与智能体归属；随机决定 `humanSeat`（先手 HUMAN/AI/RANDOM）；引擎 `initial(players, seed)` 生成状态并写入 `ruleVersion`；保存 `game_match` 后写 `@initial` 快照。唯一键 `uk_match_command(user_id,command_id)` 兜底并发重复开局。
- **动作**：`GameServiceImpl.act`（:327）先查 `commandId` 是否已执行；`store.active(row, expectedVersion)` 校验版本与 PLAYING；确认人类回合且无在途 AI 任务；`MatchStore.apply` 执行规则、追加最近 100 条 `moves`、写入 `game_move` 快照；`casMatch` 失败即 409。
- **回合设置**：`GameServiceImpl.settings`（:411）要求无在途AI任务且引擎 `canConfigure` 为真；飞行棋不在MOVE阶段，大富翁处于无待决事务的管理边界；可改 mode/reasoningEffort/thinkingEnabled，或替换同数量 AI 席位；`configVersion` 自增，旧任务使用已持久化快照。
- **AI 托管**（`GameServiceImpl.autopilot`，:351；`POST /game/matches/{id}/autopilot`，权限 `game:match:play`，严格 DTO `Autopilot{expectedVersion,enabled,agentId?}`）：
  - 状态存 `game_match.payload.autopilot={enabled,agent}`，**无数据库迁移**；开启时把个人智能体整份快照进对局（之后的编辑/删除不影响进行中对局），`agentId` 省略时沿用当前代打者，否则取第一个个人智能体，没有则用内置常量「七洛托管」。代打者必须属于本人（否则 404）。
  - **版本中性**：经 `MatchStore.touch` → `touchMatch` 只改 `payload`，不递增 `version`、不改 `update_time`、不写回放事件，因此不作废在途对手任务；同状态重复提交幂等，不需要 `commandId`。
  - **开关规则**：托管任务在途时更换代打者 409（同代打者重复开启为空操作）；关闭时把在途托管任务经 `AiJobService.cancelLocked` 置为 `CANCELLED` 并退还尚未发起的预留，已发出的调用仍按实际/保守用量结算，迟到答案由 `finish` 的 `!isActive` 守卫丢弃，玩家可在同一版本立即手动行动。
  - **同回合限制**：`uk_job_turn(match,version,seat)` 使每回合每席位只有一条任务，被接管取消的托管回合必须由玩家手动完成，同回合再次开启返回 409（视图 `job.version` 供前端提示）；不重开旧行、不删任务，保证审计与计费干净。
  - **加锁顺序**：开关事务固定为 `lockOwner` →（需要退还时）日账本 → `lockMatch` → `lockJob`，与 `prepare`/`finish`/`begin` 一致，避免与任务创建互相死锁。
  - **投影**：`MatchStore.view` 只输出 `autopilot{enabled,id?,name,avatar,personality}`（从未开启为 `null`），代打者的模型编号与描述只留在服务端快照；`job` 额外公开 `seat`、`version`，托管任务带 `autopilot=true`；托管落子 `moves[].hosted=true`，`source` 仍为真实模型/规则来源。
- **放弃/回放**：`abandon` 将 PLAYING 改为 ABANDONED 并写 `@abandon` 快照；`replay` 仅允许非 PLAYING，按 `game_move.seq` 返回 `frames/events/decisions`，不回传种子、对手手牌或私有推理。
- **并发/幂等**：`version` 乐观锁 + `commandId` 唯一键 + `game_move` 唯一键；所有归属查询带 `user_id`；`MatchStore.view` 只投影公开字段。
- **错误码**：`GameExceptionAdvice` 对 400–599 的错误码映射为对应 HTTP 状态（409 冲突/版本、404 归属、403 权限、400 参数）；4601 额度、4602 模型、4603 排队属于业务码，保持 HTTP 200 + `AjaxResult.code` 返回，前端按业务码与消息提示。

##### 4.3.3 八款规则引擎

| 游戏 | 引擎 | 规则要点 |
| --- | --- | --- |
| 五子棋 | `GomokuEngine`（261 行） | 15×15 自由规则、黑先、无禁手、长连≥5 胜、满盘和棋；`chooseLocal` 先扫必胜/必防，再按难度做候选评分，难度≥3 加固定两层最坏应手搜索 |
| 斗地主 | `DoudizhuEngine` + `DoudizhuCards` | 3 人、54 张；叫分 0–3；牌型/炸弹/王炸/春天计倍；`chooseLocal` 只读公开视图；`sides` 覆盖为 LANDLORD/FARMER |
| 飞行棋 | `AeroplaneEngine` | 2–4 人、每方 4 架；骰子由 `seed + rollIndex` 服务端生成；6 点起飞/追加回合、连续第三个 6 作废；全部到终点获胜 |
| 大富翁 | `MonopolyEngine` + 五个支撑类 | 2–4 人、40 格、28 张地契；购买/拍卖/建拆/交易/抵押/监狱/卡牌/债务救援/破产继承；规则版本 `monopoly-qiluo-classic-v1` |
| 中国象棋 | `XiangqiEngine` + `XiangqiRules/Notation/Policy/Adjudication` | 2 人、10×9、32 子、红先；马腿象眼、九宫河界、炮架、将帅照面；将死/困毙判负；长将/重复/自然限着明确裁决 |
| 围棋 | `GoEngine` | 9/13/19 变体；提子、禁自杀、简单劫、虚着、认输、数子（白贴 6.5 目）；规则版本 `go-qiluo-v1` |
| 跳棋 | `CheckersEngine` | 中国跳棋星盘（400 手判和）与国际跳棋（强制吃子、连吃、升王即停、80 手静默判和）；规则版本 `checkers-qiluo-v1` |
| 狼人杀 | `WerewolfEngine` | 6/8 人、夜间三子阶段、白天发言投票；身份/查验/药水只存私有对象；**多人暂不开放**（夜间 `state.turn` 泄露角色持有者） |

引擎统一契约：`initial/legalActions/apply/view/chooseLocal`，另提供 `modelView`（模型可用的紧凑公开投影）、`canConfigure`（安全设置边界）、`outcomes`（逐席位结果，多人结算扩展点）与 `sides`（阵营键，同阵营真人不转分）。`apply` 先深拷贝、非法动作不改原状态；`view` 是白名单投影；`chooseLocal` 只读取本席位可见信息，也是多人 AI 补位/代管/超时代走的唯一策略。大富翁的 `legalActions` 是有限代表候选，不是所有人工报价/交易组合的穷举；`apply` 独立验证人工意图。规则版本由 `GameRuleVersions` 固定，旧版本存档不能续局。

**象棋规则边界（2026-10-30）**

- 棋盘状态是 10×9 整型矩阵，正红负黑，`abs` 1 将/帅、2 士/仕、3 象/相、4 马、5 车、6 炮、7 兵/卒；动作只有 `XIANGQI_MOVE` 与 `XIANGQI_RESIGN`，认输不进入 AI 候选。
- 合法着法前三层基准为 44 / 1920 / 79666（开局/一步/两步），`legalActions` 完整返回并按战术排序，`AiDecisionService` 只截取最多 64 个候选，必胜/应将和本地最优动作优先保留。
- 重复局面采用明确产品口径：单方持续将军判负，双方持续将军判和，其余三次重复局面判和（`REPETITION_DRAW`）。**未实现赛事规则中的捉/兑/献/闲细分裁判，不声称赛事认证**；该口径保证对局不会停在无法操作的“待裁决”阶段。
- 自然限着：每方 60 着无吃子，单方 10 次以外的将军不计入；兵卒移动不重置计数。`endReason` 会写入 CHECKMATE/STALEMATE/RESIGNATION/PERPETUAL_CHECK/MUTUAL_PERPETUAL_CHECK/REPETITION_DRAW/NATURAL_LIMIT。
- 复杂循环曾采用 `ADJUDICATION_REQUIRED` 阶段，但服务层缺少解除入口，会在 2026-10-30 交付前改为上述可解释和棋规则；不要重新引入无解除路径的阶段。

**大富翁实现与规则边界（2026-10-29）**

- **布局与初始化**：原创海湾地名，标准40格功能分布；初始1500游戏币、经过出发港200、固定税200/100、免费停车无奖池。经济表集中在 `qiluo/qiluo-system/src/main/java/com/qiluo/system/game/engine/MonopolyData.java`；不涉及真钱或充值提现，不新增数据库表、菜单或权限。
- **金额**：所有状态和动作金额以百分之一游戏币的 `long` 整数保存，150000表示1500，750表示7.50。公用事业抵押本金75的10%利息精确为7.50；竞拍报价须为整游戏币。`MonopolyEconomy.java:52` 检查负余额与加法溢出，`GameContracts.java:73` 校验金额上限、资产列表与精确动作字段。
- **决策与恢复**：`state.turn` 是当前必须决策的席位，`state.monopoly.turnOwner` 是原回合所有者。`MonopolyFlow.java:56` 开启全体存活席位管理窗口；私有 `_monopoly.queue` 保存剩余结算。购买/竞拍/交易/债务/抵押继承在完成当前动作后交接席位，不中断在途模型任务。阶段为 `MANAGEMENT/BUILD_REQUESTS/ROLL/JAIL/PURCHASE/AUCTION/TRADE/DEBT/TRANSFER/FINISHED`。
- **建筑库存**：全体建造意向收集完成再分配库存；房荒逐栋或逐酒店竞拍。均匀建拆、四屋换酒店时返还房屋、拆酒店需要银行有四屋；缺屋时可整组按标准半价清售。竞拍价不改变后续售房使用的标准半价。
- **交易与抵押**：支持现金、多地契和出狱卡；双方资产清单不得重叠，有建筑的街区不可直接转让或抵押。接受时原子校验双方现金、所有权和转入利息；保留抵押先付10%，以后解押再付本金和10%。主动交易费用不足拒绝；破产继承费用不足可再次进入救援。
- **监狱与卡牌**：连续第三次双骰相同直接入狱、不走本次落点；最多三次尝试出狱，第三次失败先付50再按已掷点数走，双骰出狱不追加掷骰。两组卡牌开局洗牌后循环，出狱卡持有期间移出；最近车站双租、最近公用事业额外双骰计租、后退三格继续触发落点。
- **破产**：有足够可变现资产时不可直接宣告破产；不足先救援，可售房、抵押或合法交易。欠玩家时建筑返银行、资产转债权人并处理抵押费用；欠银行时清除抵押后按格号拍卖，出狱卡归堆。多人收付款按席位顺序处理，跳过破产者未发生的后续付款；全部待结算完成再判终局。
- **AI**：`MonopolyPolicy.java:42` 按动作类型保留最多64个合法代表，涵盖买地、建造、拍卖、交易、救援和推进动作；本地评分不读未来随机源。`MonopolyEngine.java:303` 的模型视图省略地名及重复的effects/actions，真正候选由模型上下文单独携带。仍沿用现有模型网关、期限、账本与回落机制；唯一动作是在任务执行阶段规则直达，不能描述为“预留前跳过额度”。
- **投影与回放**：`MonopolyEngine.java:253` 按嵌套字段白名单输出 `monopoly`，不返回 `_monopoly`。`MatchStore.java:129` 记录公开 `effects` 与双骰 `randomEvent.diceValues`；回放仍是完整已保存快照，不重新随机，也不是仅最后100条操作。当前回放接口仍一次性加载全局，未新增分页或完成超长局性能验收。
- **前端**：`MonopolyBoard/Icon/City/Deed/Trade.vue` 与 `MonopolyRules.ts/Monopoly.scss` 提供SVG轻3D建筑、棋子、骰子、地图/路线/地契浏览、资产簿、自由报价、多资产交易、救援和后果确认。主题沿用项目token，首次载入和只读回放不伪造骰子；确认后只做短暂视觉强调，不代表逐格3D动画已验收。
- **观战与设置**：`useGameMatch.ts:29` 在人类破产后暂停新AI任务，明确点击“继续观战（可能调用付费模型）”才继续；已在途任务仍可完成。`GameMatch.canConfigure` 是服务端引擎的边界判断，前端额外排除在途任务，不能仅用飞行棋的MOVE阶段推断所有游戏。
- **数字版差异**：顺序竞拍、退出后不可重入、统一管理窗口、自动收租、固定税率为本版明确裁决；不是某一商业原版美术和全部线下操作时机的逐项复制。

##### 4.3.4 AI 回合流水线

1. **准备（短事务）**：`AiJobService.request`（:61-85）→ `prepare`（:87-155）先锁用户、日账本、对局；若同版本已有任务则直接复用（不重复收费）；校验 AI 回合——人类回合只有 `payload.autopilot.enabled` 为真时才允许创建任务，并在任务载荷写 `autopilot=true`；按 mode 裁剪 TEXT/DECISION 配置；计算 calls/tokens 预留；额度不足则清空模型配置并记录“本地策略接管”；插入 `game_ai_job`（`uk_job_turn` 唯一）后投递 `gameAiExecutor`。队列满时直接本地接管。
2. **执行**：`run`（:163-191）`claimJob` 将 QUEUED → ANALYZING；`AiDecisionService.decide` 生成合法动作/候选/上下文；TEXT 模型产出策略摘要，DECISION 模型选择 actionId；每个请求前检查租约剩余并写任务阶段（ANALYZING/DECIDING）。决策主体由 `actor`（:158）统一解析：托管任务沿用任务快照里的代打智能体，对手席位读取 `agentsBySeat`。
3. **校验**：`AiDecisionService.validate`（:117-141）只允许字段 `actionId/summary/probabilities/confidence`；actionId 必须命中候选；决策模型概率键完整且总和为 1；置信度低于 `game.ai.confidence-threshold` 拒绝。
4. **收尾**：`finish`（:241-276）短事务内重新锁用户/账本/对局/任务；仅当 PLAYING、版本、席位匹配且未过期时应用动作；否则标记 CANCELLED 丢弃迟到答案；释放未使用预留，剥离 job payload 中的 `models`/`snapshot`，更新账单。被接管取消的托管任务在此处因 `!isActive` 直接返回，不落子也不重复退款。
5. **恢复**：`recoverExpired`（:279-289）每 2 秒取一个过期任务，`fallback` 用 `chooseLocal` 完成当前回合；绝不自动开始下一回合或重新付费。

托管回合（AI 代替玩家操作人类席位）：`AiDecisionService.context`（:202）在“席位 = `humanSeat` 且快照 `autopilot.enabled`”时向模型上下文写入 `autopilot=true`；`LangChainTextClient` 与 `SystemOneClient` 只在固定指令里追加一句托管声明（“代替玩家托管其席位，只能使用该席位可见的信息与合法候选”），对手席位的请求不携带该标记。模型视图仍走 `engine.modelView(state, seat)` 的席位投影（斗地主托管模型只看得到人类手牌），动作、随机结果与胜负仍由规则引擎裁决，计费走本人账本。

模式语义：`HYBRID`（文本分析 + 决策选择）、`TEXT_ONLY`（文本模型选择）、`DECISION_ONLY`（System One 选择）；三者失败都回落 LOCAL。规则直达（唯一合法动作）不调用模型。

##### 4.3.5 模型注册表与能力声明

- `GameModelServiceImpl.save`（:88-130）：校验 `id` 与新增/更新匹配；TEXT 必须 OPENAI，DECISION 必须是 TYPESAFE/ALIYUN；`GameModelCapabilities.normalize` 校验温度、思考预算、推理等级、默认模型必须开放；`defaultModel` 每类唯一，使用 `sys_config` 行锁作为互斥点；后置 `clearOtherDefaults`。
- 能力字段：`structuredOutput`（JSON_SCHEMA/JSON_OBJECT/TEXT）、`thinkingType`（NONE/REASONING_EFFORT/ENABLE_THINKING）、`reasoningEfforts`、`temperature`、`thinkingBudget`、`maxTokens`、`contextTokens`、`timeoutSeconds`。未提交的加法字段保留原值；新配置采用安全默认。
- 投影：管理员看到 `baseUrl` 与凭证掩码 `********`；玩家只看到已开放模型，且 `baseUrl`/`credential` 为空（`projection` :75-85）。
- 任务快照：`snapshot`（:157-183）按智能体显式选择或同类默认模型生成不可变配置；明确选中的模型失效时不会擅自换收费模型；无可用模型则本地接管。
- 测试：`test`（:185-208）只接受空请求，固定样例 `{A}`，10 秒总期限，共享并发与额度；不能传自定义提示词。

##### 4.3.6 受控模型网关与出站安全

- **协议路由**：`GameModelGateway.call`（:18-39）TEXT → `LangChainTextClient`（OpenAI-Compatible `/chat/completions`），DECISION → `SystemOneClient`（完整 `/systemone` 端点）。
- **无重试/无流式**：`OpenAiChatModel.maxRetries(0)`、`logRequests/logResponses(false)`、`returnThinking(false)`；`SafeModelHttp` 的 `execute` SSE 分支直接抛错；`disableAutomaticRetries`、`disableRedirectHandling`、`disableCookieManagement`。
- **期限**：单请求总预算最多 50 秒；DNS 解析、连接、读取共用单调时钟；连接建立时再次检查期限；调度器到点强制关闭连接。
- **源站白名单**：`GameModelSecurity.validateEndpoint` 只允许 `game.ai.allowed-origins` 中的 origin；非 HTTPS 还需 `game.ai.private-origins`；路径禁止 `%`、`..`、反斜杠；连接期 DNS 解析结果再次校验：回环/私网默认拒绝，仅 `private-origins` 显式授权后允许；链路本地、组播、云元数据（AWS IPv6/NAT64/6to4/Teredo 等）始终拒绝。
- **凭证**：`QILUO_GAME_MODEL_*` 环境变量引用或 AES-GCM 密文（主密钥 `QILUO_GAME_MASTER_KEY`，Base64 32 字节，AAD `qiluo-game-v1`）；缺失/无效主密钥时拒绝保存加密凭证；任何异常都不回显具体原因。
- **响应约束**：HTTP 2xx、响应 ≤1MB、必须恰好一个 choice、`finish_reason=stop`、拒绝 `refusal`/`tool_calls`/截断；最终 JSON 必须是对象，长度 ≤8192。System One 额外校验问题类型、候选数量、概率分布、上下文预算（阿里云 65536/其他 32768，取配置值更小者）。

##### 4.3.7 额度、计费与并发

- `sys.game.quota` JSON：`dailyCalls`（1–100000）、`dailyTokens`（1024–1e9）、`rpm`（1–600）、`concurrency`（1–8）；默认 `1000/1000000/30/1`。配置损坏或越界直接抛 QUOTA，不隐式截断。
- `AiBillingService.limits`（:40-55）直读数据库 `sys_config`（不依赖旁路缓存），保存额度后主动删 `sys_config:sys.game.quota`。
- `reserve`（:83-93）在日账本中同时加 calls/tokens；`release`（:96-104）只退还尚未发起的预留；`call`（:112-139）在事务外发请求，收到真实 usage 按真实值结算，未知用量按预留保守计量，请求前拒绝退还调用次数。
- 并发：`active(owner)` = 在途任务 + 最近 50 秒内 PENDING 的管理员测试；管理员与玩家同一上限；RPM 用 `recentCalls`（排除 REJECTED）计算。
- 账本不清理；调用记录与已结束对局由 CleanupHandler 清理。

##### 4.3.8 前端对局体验

- 开局页 `views/game/detail/index.vue`：加载目录/模型/智能体，校验 AI 席位数、模型类型与能力声明；支持个人智能体一键载入、模式/先手/推理强度/思考开关；`commandId` 在重试间保持稳定。
- 对局页 `views/game/play/index.vue`：`useGameMatch` 驱动串行请求链；AI 回合或任务在途时每 2 秒轮询，`/updates` 只读；玩家动作提交带 `expectedVersion` + `commandId`；支持全屏/沉浸、减少动画、回合设置（同人数替换 AI）、放弃/离开确认。
- 局内 AI 托管：工具栏「AI 托管 / 托管中 · 代打者」打开弹窗，选择个人智能体（留空走服务端默认代打）后开启；托管期间棋盘禁用，`useGameMatch` 在“托管开启且轮到人类席位”时按同一串行链请求 `ai-turns`，页面隐藏/离开即停止发起新的托管回合（与参考版纯前端一致，服务端不自动续回合）。横幅提示「AI 托管中」并提供「立即接管」；`autopilotToggle` 失败只弹 Toast、不打断轮询链；被接管取消的当回合，弹窗按钮禁用并说明需手动完成。活动面板把托管落子标为「托管」、任务标题显示「托管回合状态」。
- 对局记录 `views/game/history/index.vue`：状态筛选、搜索、回放弹窗（播放/暂停/速度/帧滑块），展示策略摘要、候选分布、置信度（明确“不是胜率”）。
- 我的智能体 `views/game/agents/index.vue`：名称/头像/性格/描述/难度/文本模型/决策模型；删除不影响已有对局快照。
- `views/game/support.ts`：`useGameRoute` 处理复用路由实例的归属；`useGamePage` 统一可见性/AbortController/串行读写；`replayTimeline` 校验事件与帧数量/序号。
- `views/game/BoardStage.vue` + `cardHints.ts`：五子棋落子、斗地主选牌/提示、飞行棋掷骰/选飞机；本地提示只用于选牌，不构成权威。

##### 4.3.9 本地模拟（dev:mock）

`npm run dev:mock` → Vite `--mode mock` 加载 `src/mocks/plugin.ts`，在代理之前截断 `/dev-api` 与 `/__mock/scenario`。`vite.config.ts:14` 显式定义mock模式的 `VITE_APP_BASE_API=/dev-api`，不依赖只在development模式加载的环境文件，避免登录请求落到页面HTML。普通开发仍沿用环境配置，生产构建显式拒绝mock模式。

模拟服务覆盖登录、六项目录（五款棋类 + 文字冒险）、模型、智能体、对局、动作、AI回合、托管开关、设置、放弃、回放、冒险工坊/阅读器与管理页；响应统一带 `simulated: true`，错误带 `simulated ·`。象棋模拟只用于界面验证，重复/自然限着以 Java 引擎为准；冒险模拟只提供内置三章文本，不访问模型、不模拟真实费用或合规审核。设置入口与响应的 `canConfigure` 使用同一边界判断，不允许在拍卖、交易、监狱或债务中越界修改配置。托管开关与真实服务端同语义：版本中性、开启时快照代打智能体、人类回合只有开启托管后才创建任务、关闭即取消在途托管任务且不落子、被取消的当回合不能重新开启；内置兜底人设为「七洛托管」。演示账号为 `mock-player/mock-admin`（模拟模式登录页已预填演示密码）。

基础场景为 `normal/slow/timeout/invalid/quota/offline/near-win/near-loss/estimated/model-alias/no-default`；大富翁新增 `monopoly-buy/monopoly-auction/monopoly-trade/monopoly-debt/monopoly-jail/monopoly-build/monopoly-transfer`（`fixtures.ts:5`），通过 `POST /__mock/scenario` 切换。实现拆为 `monopoly.ts/monopolyData.ts/monopolyTrade.ts`。**模拟卡组与建房申请仍为简化实现，仅用于UI开发；不能替代Java完整规则或证明真实模型/数据库联通。** 象棋与冒险的 `simulated` 成功同样不能证明真实引擎裁决、模型生成或数据库持久化。

dev:mock 另含好友/房间邀请 12 端点（字段、中文错误码、失效邀请谓词与 presence 对齐真实契约；`tests/mock.friends.spec.ts`）与菜单 `GameFriends`（`fixtures.ts` `gameRoutes`）；单人/SOLO 终局与放弃写入历史摘要（`recordSoloHistory`）、种子历史可回放、`simulated-adventure` 存档可读且重置保留；房间局与单人练习房 `arena` 恒 `MULTI`，`unratedReason` 按真实参与者数取 `SINGLE_HUMAN`/`NO_HUMAN_OPPONENT`（对齐 `MatchSettlement.overallReason`）；`PlayerAvatar` 去 `lazy`，仅 `http(s)://` 或 `/` 开头视为图片地址（`human`/`orbit` 等非 URL 标识走首字徽章）；`api/game.ts` 的 `gameErrorText` 对 HTTP 4xx 优先取 `response.data.msg`。GO/CHECKERS 联机保持 `available=true`，由 `src/mocks/go.ts` / `src/mocks/checkers.ts` 提供最小可玩模拟引擎（`mocks/engine.ts` 增加 `variant` 第 7 参，`tests/mock.goCheckers.spec.ts` 覆盖；简化规则以真实后端为准）；棋盘主题弹层为工具栏触发按钮 + 弹出层 `role="radiogroup"`（`BoardThemeMenu.vue`），弹窗焦点闭环（`aria-hidden` 警告为 0）。

##### 4.3.10 文字冒险：独立叙事子系统

- **入口与权限**：`AdventureController` 提供 `/game/adventures/scripts|{id}|{id}/updates|{id}/actions|{id}/abandon|{id}/content` 与 `POST /game/adventures`；目录读 `game:plaza:list`，开局/行动/放弃 `game:match:play`，读取/正文 `game:match:query`；不加 `@Log`，身份只来自认证上下文。
- **数据**：复用 `game_match` 的 owner/CAS/`version`，冒险状态放在有界 payload；每次正文写 `game_adventure_content`（`uk_adventure_content_seq(match_id,seq)`），`game_move` 只存有界事件与游标，不复制全文。`GET .../content?afterSeq&limit` 按 owner 与 seq 分页，不重新生成。
- **任务**：`game_ai_job.kind='NARRATIVE'`、`seat=NULL`、`request_key=OPEN:<commandId>`/`ACT:<commandId>`；保留 `uk_job_turn` 并新增 `uk_job_request(match_id,kind,request_key)`。一个冒险同时最多一个推进任务；阶段仍复用 QUEUED/ANALYZING/DECIDING/COMPLETED/FALLBACK/CANCELLED，细分步骤写 payload；50 秒总期限、事务外请求、无重试、无流式，迟到/放弃不落地，恢复不重新付费。
- **剧本与生成**：`AdventureScripts` 内置 `HARBOR`（雾港来信）、`SPACE`（星港回声）、`MOUNTAIN`（青岚行记）、`FOREST`（拾光森林）各三章，`CUSTOM` 使用私人世界设定；`useModel=false` 走内建文本且自由输入不可用，`CUSTOM` 必须启用可用 TEXT 模型，无模型明确失败。模型先解释意图、再由服务端裁决、再生成/审核；模型不能直接改资源、物品、胜负；`AdventureValidator` 校验实体引用、选项可达、代价/奖励上限，隐藏谜底、未揭示地点与随机源不进入公开投影。
- **计费与降级**：生成与独立审核共享 `game_ai_usage_daily`、RPM 和并发上限，管理员无豁免；阅读、刷新、背包、回放不产生模型费用。审核异常关闭自由生成；已裁决的失败可用内置文本表达同一结果并标记 `BUILTIN`，未理解行动不得擅自推进。
- **前端**：`views/game/adventure/index.vue`（工坊：四剧本、私人世界、篇幅、模型开关）与 `play.vue`（章节正文、目标、3–4 选项、≤300 字自由行动、状态/背包/线索/地点、只读回顾）。`useAdventure` 只在已有在途任务时串行轮询；`listMatches` 为 `GameMatch | AdventureMatch` 判别联合，记录页按类型分流。
- **合规边界**：内容审核、生成标识、举报处置与最小化留存属于技术措施；面向中国大陆公众上线仍需另行确认网络游戏出版审批、实名防沉迷、生成式 AI 备案/安全评估与生成合成内容标识。免费、私人剧本或“18+”提示都不构成豁免。

##### 4.3.11 联机大厅、多人对局、排行榜、历史与在线会话

- **契约与严格解析**：输入契约 `LobbyContracts`（153 行，`qiluo-common/.../game/LobbyContracts.java:21`）定义 `Visibility/RoomStatus/QueueStatus/Arena/MatchStatus/Outcome/Board/SeatControl/FriendRelation/FriendPresence/EndReason/UnratedReason` 与 `CreateRoom/JoinRoom/Ready/AiFill/QueueRequest/FriendTarget`，以及好友上限常量 `MAX_FRIENDS=200`/`MAX_PENDING_REQUESTS=100`/`MAX_PENDING_INVITES=100`/`MAX_SEARCH_RESULTS=20`/`MAX_FRIEND_KEYWORD=64`；`GameWebConfiguration.canRead(Type/Class)` 两处把 `clazz.getEnclosingClass() == LobbyContracts.class` 加入严格 JSON 白名单（`GameWebConfiguration.java:87-99`），未放宽 `GameContracts`。房间号是 6 位数字字符串（保留前导 0），分页默认 20、上限 100，关键词上限 64。
- **端点**：`GameLobbyController`（`GameLobbyController.java:29`）13 个端点：#1 `GET /game/lobby/rooms`、#2 `GET /game/lobby/me`、#3 `POST /game/lobby/rooms`、#4 `POST /game/lobby/rooms/join`、#5 `GET /game/rooms/{id}`、#6 `POST /game/rooms/{id}/ready`、#7 `POST /game/rooms/{id}/ai-fill`、#8 `POST /game/rooms/{id}/leave`、#9 `POST /game/rooms/{id}/start`、#10 `POST /game/rooms/{id}/cancel-start`、#11 `POST /game/matchmaking`、#12 `GET /game/matchmaking`、#13 `DELETE /game/matchmaking`。`GameSocialController`（`GameSocialController.java:20`）4 个端点：#14 `GET /game/leaderboard`、#15 `GET /game/history`、#16 `GET /game/history/stats`、#17 `GET /game/sessions`。权限：房间列表与排行榜 `game:plaza:list`；房间/队列读取同时接受 `game:plaza:list,game:match:query,game:match:play`；写操作与开局 `game:match:play`；历史/统计/会话 `game:match:query`。两个 Controller 都不加 `@Log`。
- **房间**：`game_room` + `game_room_member`；`RoomService.create/join/ready/aiFill/leave/start/cancelStart`。准备=参加下一局，房主恒视为已准备；开局只带入在场且已准备成员，新成员加入才重置其他人的准备；房主离线超过 `sys.game.room.offlineSeconds`（默认 90 秒）转给最早加入的在场成员，无人在场则解散；`seat_no` 与 `RoomView.mySeat/RoomMember.seat` 都是 **1 基**展示槽位。房间号 `%06d` 生成并保留前导 0，私有房不进列表。对局结束在对局终态同一事务内删除房间行（`MatchPlayerMapper.deleteRoomByMatch/deleteRoomMembersByMatch`）。
- **匹配**：`game_match_queue` 主键 `user_id`（一人一队）；池键 `(game_type,variant,players)`；`MatchmakingService.pair` 以入队最早的非后台者为锚点，候选按（与锚点积分差升序、入队时间升序、user_id 升序）取前若干名，补满到桌面上限，空位由本地策略 AI 补齐；**请求者不在选中集合时仍让其他人成桌但返回 QUEUED**。配对在同一事务内建房（房主=锚点）并写 `auto_start_at`，10 秒倒计时结束由成员下一次轮询触发开局；结束时有人在后台/离线则取消并退回等待房。队列离线超过 `sys.game.queue.offlineSeconds`（默认 90 秒）出队。
- **多人对局**：`MultiplayerMatchService.createMultiplayer` 初始化 `payload.arena=MULTI`、`humans`、`source`、`roomId`，写 `game_match_player` 参与者行；`MatchStore.view(row, seat, job)` 按请求者席位投影，`seats[]` 额外给 `control/hosted/online/offlineSince`，`moves[].hosted` 语义扩为“该步不是该席位人类本人走的”。视图新增 `arena/mySeat/turnAutomated/turnDeadline/turnRemainingMs/timeoutCount/timeoutLimit/hostedSteps/offlineSeconds/turnSeconds/myOutcome/endReason/rated/ratingDelta/ratingAfter/unratedReason`；`job` 在多人局恒为 null。`POST /game/matches/{id}/ai-turns` 在多人局只做行锁内 `chooseLocal` + `MatchStore.apply`，不建任务、不计费；`autopilot`/`settings` 返回 409。
- **掉线、退出与超时**（`GameServiceImpl.adjudicate/aiTurn`，`MatchExpiryService`）：2 名真人一方离线超 `sys.game.match.offlineSeconds`（默认 120 秒）或主动退出 → 判负（对方 WIN）；双方同时离线超阈值 → `MUTUAL_OFFLINE` 中止、不计分；≥3 人局离开/超时 → `payload.systemSeats` 永久代管，回来即恢复手动；同一席位累计 3 次回合超时 → 视同离开（2 人判负/多人转代管）；全员离线超 `allOfflineMinutes`（默认 10 分钟）→ `ALL_OFFLINE` 作废。多人大富翁只在存活席位 ≤1 时由引擎终局；“全部真人已破产但仍有多名 AI 存活”没有额外提前结算（D7 该条未实现）。回合时限 `turnSeconds`（默认 180 秒，象棋/围棋/大富翁覆盖 300；配置 0 全局关闭），只代走、不判负。旧存档缺 `arena` 视为 SOLO 且永不自动超时；1 名真人的 AI 补位房按单人 14 天阈值。（`MatchRules.java:45-82`）
- **结算与积分**：`MatchSettlement.apply/end` 是唯一终局入口，与终态同事务写参与者结果、`game_player_stats`、`game_rating_log`、删房；幂等靠状态守卫 + `uk_match_player_*`/`uk_rating_log_match_user`。`RatingCalculator`（`RatingRules.java:16-31`）按 `E_ij=1/(1+10^((R_j-R_i)/400))`、`Δ_i=Σ_j (K/(m_i×m_j))×(O_ij-E_ij)` 成对计算，`j` 只遍历不同阵营真人；HALF_UP 取整后由 user_id 最大者吸收残差；下限 100，触底记 `floored`。只统计“≥2 真人且存在跨阵营真人对手”的联机局，房间局与匹配局都计分；斗地主 2 真人同阵营（AI 地主）→ `NO_HUMAN_OPPONENT` 不计分；全员离线/超时未完成不计分。
- **排行榜**：`LeaderboardServiceImpl.leaderboard` 同响应返回 `rows` 与 `me`；`RATED` 按积分降序→胜场→场次升序→user_id，`AI` 按对 AI 胜场→胜率→场次升序→user_id；上榜门槛 `sys.game.rating.minRatedGames`（默认 5），未满显示 `provisional/remaining`；只公开昵称与头像。`Leaderboard` 字段 `gameType/board/total/page/pageSize/minRatedGames/rows/me`。
- **历史与统计**：`HistoryService.history` 在 SQL 侧 `JSON_EXTRACT` 取摘要（不解析 payload），分页默认 20/上限 100，行含 `arena/source/status/outcome/endReason/mySeat/seatCount/opponents(≤3)/opponentCount/moveCount/durationMs/rated/ratingDelta/ratingAfter/unratedReason/leftEarly/replayable/title/chapter`；`ADVENTURE` 只出现在历史列表。`historyStats` 返回 `total/solo/multi/games[8]`，`solo` 来自 `game_player_stats.ai_*`，`multi` 从 `game_rating_log` 聚合（`WHERE scored=1 OR unscored_reason <> 'SINGLE_HUMAN'`），两桶不混算。
- **在线会话**：在场与可续期分离。`GAME_PRESENCE_KEY = "game:presence:"`（Hash：`u{userId}`→epoch ms、`h{userId}`→"1"/"0"，TTL 25 小时）、`GAME_ROOM_TOMBSTONE_KEY = "game:room:tombstone:"`（10 分钟）；`/game/sessions` 走 SQL，不写 Redis 会话摘要（`GAME_SESSION_KEY` 已删除，`CacheConstants.java:58,63` 只保留上述两个前缀）。`LobbySessionService.sessions` 用 `soloIdleDays`/`multiIdleHours` 在 SQL 过滤，排序为联机且轮到我 → 联机 → 单人，同组 `update_time` 降序、`id` 升序。`/game/sessions`、`/game/lobby/me`、`/game/rooms/{id}` 不推进回合、不创建任务、不产生模型费用。
- **部署与缓存**：单文件 `qiluo.sql` 统一包含联机 7 表、9 个配置键（`:937-953`）、3 个大厅菜单（`:875-877`）与 `game_player` 授权（`:928-935`）。`GameWebConfiguration.NoSharedCacheInterceptor` 对 `/game/**` 统一写 `Cache-Control: no-store, no-cache, must-revalidate, max-age=0`、`Pragma: no-cache`、`Expires: 0`（`GameWebConfiguration.java:61-76`）。
- **已知限制**：狼人杀多人未开放；无回合超时判负、观战切换、踢人/聊天/密码/改设置、赛季与衰减；无 `game_player` 的邀请者 404；同 IP 多账号可能触发分层限流；房号可枚举（限流兜底）；`hostedSteps`/回放只统计最近 100 步。前端以 `usePolling` 串行轮询（大厅 4 秒、房间/匹配 3 秒），隐藏页面约 15 秒低频心跳且不判离线，429/423/超时按瞬时故障退避、不停链。

##### 4.3.12 好友系统（申请—同意、搜索、房间邀请、红点）

- **入口与权限**：`qiluo\qiluo-admin\src\main\java\com\qiluo\web\controller\system\game\GameFriendController.java:28` 提供 12 端点。读（`game:plaza:list`）：#1 `GET /game/friends`、#2 `GET /game/friends/summary`、#3 `GET /game/friends/search?keyword=`；写（`game:match:play`）：#4 `POST /game/friends/requests`、#5 `POST /game/friends/requests/{requesterId}/accept`、#6 `.../reject`、#7 `DELETE /game/friends/requests/{targetId}`、#8 `DELETE /game/friends/{friendId}`、#9 `POST /game/rooms/{roomId}/invites`、#10 `DELETE /game/rooms/{roomId}/invites/{userId}`、#11 `POST /game/friends/invites/{roomId}/accept`（返回 `RoomView`）、#12 `POST /game/friends/invites/{roomId}/reject`。不新增权限字符、不加 `@Log`、继承 `/game/**` no-store；身份只取认证上下文，非当事人一律 404。仅持 `game:match:play` 的自定义角色读好友端点 403（Q-02 按冻结实现）。
- **契约**：`FriendTarget{@NotNull Long userId}` 是 `LobbyContracts` 的直接嵌套 record，自动命中 `GameWebConfiguration` 严格 JSON（未知字段/重复键/尾随 JSON/字符串数字/浮点/空串/null → 400「请求参数或动作格式不符合契约」）；`FriendService`（`qiluo\qiluo-common\src\main\java\com\qiluo\common\game\api\FriendService.java:20`）12 方法返回 `ObjectNode`；响应字段 `friends[{userId,nickName,avatar,presence,createdAt}]`、`incoming/outgoing[{userId,nickName,avatar,createdAt}]`、`invites[{roomId,roomCode,gameType,gameName,fromUserId,fromNickName,fromAvatar,createdAt}]`、`sentInvites[{roomId,roomCode,toUserId,toNickName,toAvatar,createdAt}]`、`summary{incomingRequests,invites,pending}`、`search{items[{userId,nickName,avatar,relation}],truncated}`，与 `types/lobby.ts` 及 `sql/game-openapi.yaml`（1.6.0，12 条新路径）逐字一致。HTTP 错误真实状态 400/401/403/404/409 + 中文 msg；缺表 500。
- **数据**：`game_friend`（双向各一行）、`game_friend_request`、`game_room_invite` 仅存待处理、无 `status` 列、终态即删、无外键、不参与清理（`qiluo.sql:815/825/836`）；不加 `sys_config` 键。
- **锁序与状态机**（`qiluo\qiluo-system\src\main\java\com\qiluo\system\game\lobby\FriendServiceImpl.java:54`）：`sys_user`（user_id 升序 `FOR UPDATE`、去重）→ `game_room` → 关系/申请/邀请行；`TransactionTemplate` 短事务；`DuplicateKeyException` 兜底幂等；接受邀请复用 `RoomService.joinLocked`（`RoomService.java:166`，`join()` 行为不变）；需落库清理的失败提交后再抛（返回异常对象 + `unwrap`），占用类 409（已在房间/匹配/联机对局）直接回滚并保留邀请；已在本房间 200 幂等并删邀请。
- **有效邀请与上限**：`FriendMapper.xml` 的 `validInviteJoin` 片段（房间 `WAITING` + 未满 + 双方可用 + 仍好友）贯穿列表与计数；好友 200 双方校验，待处理申请/邀请 100 以“发出有效数 + 收到有效数”双向校验；搜索 trim 后 1..64、`LIMIT 21` 判 `truncated`（≤20 条）、`%_!` 用 `ESCAPE '!'`、纯数字 1..19 位精确 `user_id` 优先（溢出只按昵称）、排除自己与停用/删除账号。`summary.pending`=我发出的有效待处理申请数（不参与红点；红点=`incomingRequests + invites`）。删除好友事务内双删关系、双向申请与双方互发邀请，不踢房、不中止对局。
- **presence**：`IN_MATCH > IN_QUEUE > IN_ROOM > IDLE`，3 条批量 `IN` 查询由 `game_match_player`（PLAYING + `arena=MULTI` + `multiIdleHours`）/`game_match_queue`（`queueOfflineSeconds`）/`game_room_member`（WAITING/COUNTDOWN + `roomOfflineSeconds`）推断，阈值复用 `LobbySettings`；**不代表是否登录**、不写 Redis、不推进对局；SOLO 对局在朋友视角为 `IDLE`。
- **前端**：`views/game/friends/index.vue`（搜索添加/收到邀请/收到申请/我的好友/发出申请/删除二次确认）、`api/friend.ts`（12 封装，读接口 silent+8s）、`composables/useFriends.ts`（30 秒可见轮询、搜索防抖防竞态、逐行 busy）、`stores/friendBadge.ts` + `composables/useFriendBadge.ts`（布局层唯一红点摘要轮询：30 秒、403/404/401 静默停止、失败保留上次值、写成功后 `nonce` 刷新）、`components/game/RoomInviteDialog.vue`（房间头「邀请好友」，成员+WAITING+未满才可用）；`layout/index.vue` 侧栏与大厅顶部入口共享同一 store（>99 显示 `99+`，折叠仅圆点）。错误 Toast 只由 `api/game.ts` 拦截器统一一次，页面只保留内联错误。
- **mock 与限制**：`src/mocks/lobby.ts` 实现 12 端点（好友边/申请/邀请状态机、presence、`inviteValid` 谓词、错误码；`tests/mock.friends.spec.ts` 16 项），菜单由 `src/mocks/fixtures.ts` 的 `gameRoutes` 追加 `GameFriends`；失效申请/邀请无 TTL 仅读过滤+惰性清理（房间删除/开局/解散未挂删邀请，孤儿行占 100 上限）；未导入 `qiluo.sql` 时好友/邀请端点会因缺表 500，既有大厅接口不受影响。

### 5. 对象存储与文件上传

#### 5.1 动态客户端路由

`OssFactory` 按 `config_key` 路由存储实现：endpoint 为空 → 本地实现单例，否则缓存并复用 S3 客户端（`qiluo\qiluo-framework\src\main\java\com\qiluo\framework\oss\OssFactory.java:24-55`）。配置缓存于 Redis `sys_oss_config:list`，切换默认存储后即时生效。配置页 `secret_key` 回显 `******`，编辑保持掩码不覆盖真实密钥。

#### 5.2 本地与 S3 双实现

`LocalStorageClient`（78 行）：落盘到 `qiluo.profile`，访问走 `/profile/upload/**` 静态映射。`S3StorageClient`（219 行）：AWS S3 v2 SDK，一套实现兼容 MinIO/阿里云 OSS/腾讯云 COS；访问地址按当前默认存储动态签发（预签名 URL，`S3StorageClient.java:68-77`）。`sys_file` 只存相对 key 与元数据，不落完整 URL。

#### 5.3 上传与下载入口

通用接口 `POST /common/upload`（`CommonController.java:76-77`）、`POST /common/uploads`（:103-105）、`GET /common/download`（:46-47）、`GET /common/download/resource`（:141-142），均接入 `system:file:upload|download` 权限；校验与落盘在 `FileUploadUtils`（扩展名白名单、大小限制、文件名编码）。上传体积 10MB/20MB（`application.yml:50-53`）。头像上传走 profile 接口。`sys_oss_config` 预置 4 行：aliyun/tencent/minio 密钥留空待填（status='1' 停用），local 为默认（status='0'，`qiluo.sql:491-494`）。

### 6. 数据库设计

#### 6.1 表清单与关系

33 张表（建表行号见 1.3）：基础 RBAC 五表多对多互联；字典两表按 `dict_type` 字符串逻辑关联；参数/日志/存储/公告/限流表独立或逻辑引用；游戏十八表（含 `game_adventure_content`、联机/统计七表与好友三表）以 `user_id`/`match_id` 逻辑关联，未建数据库外键。基础业务表含 `create_by/create_time/update_by/update_time/remark` 审计列（继承 `BaseEntity`）；游戏表使用 UTC 时间与精简列（`create_time/update_time`，部分表只有创建时间）。

`sys_user` 逻辑删（del_flag），`sys_user.dept_id` 为预留可空字段并带索引（`qiluo.sql:35`）。`game_match` 的 `uk_match_command(user_id,command_id)` 同时服务开局幂等与并发兜底；`game_move` 的 `uk_move_seq(match_id,seq)` 保证回放顺序唯一；`game_ai_job` 的 `uk_job_turn(match_id,version,seat)` 保证同一局面同一席位最多一个任务；`game_room_member.uk_room_member_user(user_id)` 保证一人一房；`game_match_player` 的 `uk_match_player_user`/`uk_match_player_seat` 保证参与者与席位唯一；`game_rating_log` 的 `uk_rating_log_match_user` 让结算幂等；`game_rating_pair_daily` 主键 `(game_type,rating_day,user_low,user_high)` 保证逐对计数唯一。好友三表：`game_friend` PK `(user_id,friend_id)` 存双向两行；`game_friend_request` PK `(from_user_id,to_user_id)` 同向唯一（反向互斥由双人锁内先查后写保证，无 DB 约束）；`game_room_invite` 的 `uk_room_invite_target(room_id,to_user_id)` 同房同被邀请人唯一。

#### 6.2 初始化数据

- 账号：user_id=1 admin（超级管理员），密码为初始化数据中的 BCrypt 散列（初始密码见 README）。**没有 ry 用户**；role_id=2 `common` 角色存在但未绑定用户。
- 菜单：预置系统管理/系统监控/配置中心/数据大屏/公告/限流/文件/存储等全量菜单及按钮权限（`sys_menu`，:105 起）；游戏空间菜单（含好友）由 `qiluo.sql:859-927` 统一初始化并授权 `game_player`（`:928-935`）。
- 参数与字典：`sys.account.captchaEnabled`、`sys.account.captchaTypes`、`sys.account.registerEnabled`、`sys.site.name/title`、`sys.login.blackIPList`、密码策略、`sys.ratelimit.*`、`sys.cleanup.*`、`sys.game.quota` 等（`qiluo.sql:423-444`；12 个游戏配置键在 `qiluo.sql:937-953`）；站点名默认更新为「七洛AI游戏」（`qiluo.sql:955-958`）。
- 联机配置：`qiluo.sql:937-953` 初始化 12 个游戏配置键（其中 9 个为联机/天梯配置）——`sys.game.rating.minRatedGames`=5、`sys.game.rating.sameOpponentDailyCap`=5、`sys.game.queue.offlineSeconds`=90、`sys.game.room.offlineSeconds`=90、`sys.game.match.offlineSeconds`=120、`sys.game.match.turnSeconds`=180、`sys.game.match.allOfflineMinutes`=10、`sys.game.match.idleHours`=24、`sys.game.match.soloIdleDays`=14。越界或无法解析一律回落默认值（`LobbySettings.java`、`MatchRules.java:84-95`）；改库后需删 Redis `sys_config:<键>` 才立即生效。
- 联机菜单：`qiluo.sql:864-878` 插入 11 个游戏空间子菜单并按 `(父级,path)` 判重；父级用 `MIN(menu_id) WHERE parent_id=0 AND path='game'` 反查，不写死 ID；`qiluo.sql:928-935` 授权给 `game_player`。
- 好友：`qiluo.sql:815-848` 建 3 张表，`:878` 添加「好友」菜单并授权 `game_player`，**不新增 `sys_config` 键与权限字符**（上限 200/100/100 为 `LobbyContracts` 常量）。
- 存储配置：4 行预设，local 默认（`qiluo.sql:491-494`）。
- 公告：2 条种子公告（`qiluo.sql:553-554`）；`sys_notice_read` 初始为空。
- 数据清理：基础清理菜单/按钮（2019-2021，权限 `monitor:cleanup:*`）+ 保留天数策略（config 11-12、24：operLog/logininfor/rateLimitLog）；游戏清理策略 `gameMatch=90`、`gameAiCall=30`（`qiluo.sql:941-942`）。
- 限流：菜单 2026/2023 + 按钮 2024/2025/2027；配置键 `sys.ratelimit.*`（`qiluo.sql:433-443`）。

字段设计要点（读表先看这些）：

| 表 | 关键列 | 设计意图 |
| --- | --- | --- |
| sys_user | password、del_flag、dept_id | BCrypt 散列入库；逻辑删；部门预留 |
| sys_role | role_key、menu_check_strictly | 前后端鉴权都认 role_key；树勾选父子联动 |
| sys_menu | menu_type、perms、visible、component | M/C/F 决定路由层级；perms 是全系统权限词汇表 |
| sys_config | config_key/config_value | 运行时开关（验证码、限流、清理、游戏额度）热生效 |
| sys_oss_config | config_key、status | status='0' 即当前默认存储，全表唯一 |
| sys_file | file_key、file_type | 相对 key + 存储类型，URL 永不落库 |
| game_model_config | payload、credential、version | 凭证与配置分离；版本用于并发编辑 |
| game_match | command_id、version、payload | 幂等 + CAS + 完整局面 |
| game_move | match_id、seq、payload | 回放事件流；配置变更/放弃也写快照 |
| game_ai_job | version、seat、phase、lease_until | 唯一任务、阶段、租约恢复 |
| game_ai_call | payload.status、usageDate | 脱敏账单；PENDING/SUCCESS/FAILED/REJECTED |
| game_ai_usage_daily | calls、tokens | 预留与结算共用账本；管理员不豁免 |
| game_room | code、status、auto_start_at、match_id | 6 位邀请凭证；倒计时与开局对局号；一人一房靠成员表唯一键 |
| game_room_member | room_id、user_id、seat_no、ready、last_seen | 展示槽位 1 基；`last_seen` 判在场（默认 90 秒） |
| game_match_queue | user_id、pool 键、rating、enqueued_at | 一人一队；入队积分快照用于最近优先；心跳超时出队 |
| game_match_player | match_id、user_id、seat、outcome、rated、rating_delta | 参与者与逐席位结果；结算幂等与投影入口 |
| game_player_stats | rating、rated_*、ai_*、peak_rating、streak | 天梯与人机统计；**没有 multi_\* 列**，联机桶从账本聚合 |
| game_rating_log | scored、unscored_reason、side、delta、rule、pair_detail | 每局每人一行；账本不清理；`pair_detail` 仅供内部复算 |
| game_rating_pair_daily | game_type、rating_day、user_low、user_high、cnt | 同对手日上限逐对跳过；UTC 日、禁用 CURRENT_DATE |
| game_friend | user_id、friend_id、create_time | 双向各一行（事务成对写删）；无 status 列，删关系即物理删 |
| game_friend_request | from_user_id、to_user_id、create_time | 仅待处理、PK 同向唯一；反向互斥靠双人锁内先查后写（无 DB 约束） |
| game_room_invite | room_id、to_user_id、from_user_id、create_time | 仅待处理、uk(room,to) 同房同被邀请人唯一；无 TTL，读过滤+惰性清理 |

### 7. 扩展指引

#### 7.1 部门/岗位回填

`sys_user.dept_id` 已预留（可空、含 `idx_dept_id`），前后端无强依赖。回填步骤：`qiluo-system` 补 dept/post domain/mapper/service（补建 `sys_dept`/`sys_post` 表），`qiluo-admin` 加 Controller；`qiluo-ui` 增页面并在 `api/system.ts` 封装；追加 `sys_menu` SQL，权限字符沿用 `system:dept:*`。若需数据权限，再恢复 `@DataScope` 与部门树过滤——这会重新引入被裁掉的最大复杂度。

#### 7.2 新增业务模块挂载点

新模块（如订单）按既有边界落位：表进 `qiluo\sql\` 追加脚本；domain/mapper/service 进 `qiluo-system`；Controller 进 `qiluo-admin`（权限字符 `biz:order:*`）；视图进 `qiluo-ui/src/views/biz/order/`，接口进 `api/system.ts`（或新建 `api/order.ts`）；菜单在系统管理配置。自动获得：动态路由、按钮权限、操作日志（@Log）、分层限流、XSS 过滤（新路径需加入 `application.yml:103-106`）、Excel 导出（@Excel）。

若新模块自带独立基础设施、需要整块复用或对外抽离，可建独立 Maven 模块：仅依赖 `qiluo-common`（依赖方向 `admin → 新模块 → common`），Mapper 接口放 `com.qiluo.<模块>.mapper`、XML 放 `resources/mapper/<模块>/`——`@MapperScan("com.qiluo.**.mapper")`、`mapperLocations: classpath*:mapper/**/*Mapper.xml`、`typeAliasesPackage: com.qiluo.**.domain` 三处通配自动覆盖，零配置改动。

#### 7.3 常量与枚举统一管理（解耦约定）

响应码、状态码、协议名等公共编码**禁止内联字面量**，按分层各归其位：

- **跨模块通用项 → qiluo-common**：`HttpStatus`、`Constants`（含 `SECRET_MASK = "******"` :91、`SUPER_ADMIN_ID` :86）、`UserConstants`、`CacheConstants`、`UserStatus` 等枚举。
- **前端 → `qiluo\qiluo-ui\src\constants\`**：`common.ts`（CODE 响应码 / STATUS 状态族 / OPERATE_STATUS 日志成败族 / FLAG / YES_NO / STORAGE_KEYS）。页面与工具不得内联这些编码，标签文案仍由使用处决定。
- **游戏行业编码**：`GameType`/`Mode`/`FirstPlayer` 在后端 `GameContracts` 与前端 `types/game.ts` 双份定义；`AiPhase`/`GameCall.status` 在前端 `types/game.ts` 定义。新增时保持前后端字符串完全一致。
- **豁免项**：Mapper XML 内的 SQL 字面量、servlet 规范常量（`HttpServletResponse.SC_*`）、common 内部语义别名。

#### 7.4 数据清理目标接入（业务模块扩展点）

新业务表接入只需两步、零改动既有代码：

1. 业务模块（依赖 common 即可）实现 `com.qiluo.common.core.cleanup.CleanupHandler` 并注册为 Bean（参考 `qiluo\qiluo-system\src\main\java\com\qiluo\system\cleanup\OperLogCleanupHandler.java`）：

```java
@Component
public class XxxCleanupHandler implements CleanupHandler {
    public String getKey() { return "xxxLog"; }              // 策略键 sys.cleanup.xxxLog
    public String getTableName() { return "biz_xxx_log"; }   // 物理表名（与表总览对齐）
    public String getDescription() { return "业务流水日志"; }
    public int getDefaultRetainDays() { return 90; }
    public int cleanup(Date cutoff) { return xxxMapper.deleteBefore(cutoff); } // 按时间截点 DELETE
}
```

2. 为业务 mapper 补 `delete ... where 时间列 < #{cutoff}`（参考 `SysOperLogMapper.deleteOperLogBefore`）。

完成后该目标自动出现在【系统监控-数据清理】，可改保留天数、手动执行，并被 `CleanupSchedule` 每日 04:00 自动覆盖。约定：Handler 只做按时间截点删除；整表清空沿用各日志页既有入口；时间列建议建索引。游戏侧参考 `GameCleanupConfiguration`（`gameMatch`/`gameAiCall`），对局清理顺序固定为 `game_adventure_content` → `game_match_player` → `game_move` → `game_ai_job` → `game_match`；`game_room*`、`game_rating_log`、`game_rating_pair_daily`、`game_ai_usage_daily` 与好友三表（`game_friend`/`game_friend_request`/`game_room_invite`，仅存待处理/关系）不参与清理。

#### 7.5 日志分级与防堆积规范

日志配置唯一文件为 `qiluo\qiluo-admin\src\main\resources\logback-spring.xml`（级别唯一事实源在 `application.yml` 的 `logging.level.com.qiluo`，默认 `info`）：

- **三级分文件**：`sys-info.log`（仅 INFO）、`sys-debug.log`（仅 DEBUG）、`sys-error.log`（仅 ERROR），另有 `sys-user.log`（登录/登出/注册，logger 名 `"sys-user"`）与全量控制台。
- **防堆积**：每文件按天 + 50MB 滚动、总量硬上限（info 1GB / debug 500MB / error 500MB / user 200MB）、30 天历史（debug 15 天）。落盘目录在 `logback-spring.xml:11` 中配置。
- **模型日志必须关闭**：`logging.level.dev.langchain4j: off`、`org.apache.hc.client5.http.wire: off`、`org.apache.hc.client5.http.headers: off`（`application.yml:20-26`）。否则可能把凭证、提示词/私有上下文写入日志。
- **代码级别规约**：请求 URL/报文/上下文重组类输出一律 `log.debug`；低频安全事件（登录失败原因、限流触发、配置刷新）用 `log.info`；可恢复异常与系统错误 `log.error`。生产保持 `com.qiluo: info`；排查时临时改 `debug`，改回即止。
- 业务日志（@Log 操作日志、登录日志）走“异步落库”而非文件（`LogAspect` → `AsyncManager` → `sys_oper_log`）；游戏玩法/模型调用不走文件日志，而走 `game_move`/`game_ai_call`。

#### 7.6 新增游戏 / 模型协议

**新增棋类**（中国象棋即按此路径加入）：

1. 在 `qiluo-system/.../game/engine` 实现 `GameEngine`，保证无状态、深拷贝、白名单 `view/modelView`、`chooseLocal` 只用公开信息；多阶段玩法由引擎覆盖 `canConfigure`。
2. 在 `GameEngines` 注册类型；在 `GameRuleVersions` 增加固定规则版本；在 `GameServiceImpl.catalog` 增加目录元数据（人数、时长、规则、minAi/maxAi）。若要开放联机：在 `MultiplayerGames` 增加一行（合法人数、变体、`turnSeconds` 覆盖、`available`、`rated`、`ranked`），并实现/覆盖引擎的 `outcomes`（逐席位结果）与 `sides`（阵营键）；房间/匹配/排行/结算自动获得，不需要新表。
3. 前端 `types/game.ts` 增加 `GameType` 与状态字段；`support.ts` 增加名称/说明；`BoardStage.vue` 增加棋盘分支；`detail`/`play` 按需要适配动作形状。
4. 同步严格 `GameContracts.Action`、前端类型及 `game-openapi.yaml`。仅新增独立入口/权限时才追加幂等SQL；大富翁复用游戏目录与对局入口，无新增菜单或表。
5. 补引擎不变量测试（可复用 `EngineTestSupport`），至少覆盖：初始状态、合法/非法动作、终局、视图不泄露、本地策略合法性、种子确定性、`outcomes/sides` 与多人投影。象棋还补马腿/象眼/炮架/将帅照面/重复循环/自然限着测试。

**新增冒险剧本（不新增 GameEngine）**：在 `AdventureScripts` 增加固定 `ScriptId` 与三章安全骨架、结局条件；同步 `AdventureContracts` 枚举（如需）、剧本目录投影、前端剧本卡片与 SQL 菜单/权限；补 `AdventureRulesTest`/`AdventureValidatorTest`，验证实体引用、选项可达、必需线索可获取、资源不为负、隐藏内容不投影。生成协议改动必须同时改 `AdventureModelProtocol`、审核 schema 与 `AdventureModelHttpTest`。

**新增模型协议**：先改 `GameContracts.ModelInput` 的 provider/kind 枚举、`GameModelSecurity` 源站策略、`ModelGateway.Result`；再在 `GameModelGateway` 增加分支并补 `ModelHttpTest`/`ModelDeadlineTest` 类似用例。不要绕过 `SafeModelHttp` 直接使用 `RestClient`/`HttpClient`，否则会丢失 DNS/重定向/期限/重试约束。

#### 7.7 测试先行与隔离

- 后端测试不得启动 Spring Boot 应用、不得连接 MySQL/Redis/真实模型；使用 `GameServiceFixture` 的内存 Mapper/网关替身或 MockMvc 局部上下文。
- 前端测试不得访问网络：mock 服务在进程内；API 测试用内存 Axios adapter；页面测试挂载真实组件/路由/store。
- 修改严格解析器/契约时，优先补“拒绝未知字段、拒绝类型强转、拒绝重复 JSON”的用例；修改模型网关时，优先补“请求前拒绝不计费、超时、重定向、截断、未知 usage”的用例。

### 8. 测试体系

#### 8.1 后端（测试类与执行项数量以 `mvn test` 实际输出为准）

| 模块 | 测试类 | 覆盖重点 |
| --- | --- | --- |
| qiluo-system | `GomokuEngineTest`、`DoudizhuCardsTest`、`DoudizhuEngineTest`、`AeroplaneEngineTest`、`GameEngineInvariantTest`、`EngineTestSupport` | 原三款规则、牌型、种子确定性、视图不泄露、跨局不变量 |
| qiluo-system | `GoEngineTest`、`CheckersEngineTest`、`WerewolfEngineTest` | 围棋提子/禁自杀/打劫/数子贴目/认输；跳棋单步与连跳、强制吃子、升王、限着和棋；狼人杀夜间子阶段、预言家/女巫用药、发言投票与胜负 |
| qiluo-system | `MonopolyEngineTest`、`MonopolyPolicyTest`、`MonopolyEconomyRegressionTest` | 大富翁公开边界、恢复、策略、金额、拍卖、酒店库存、卡牌连锁与破产继承 |
| qiluo-system | `XiangqiEngineTest`、`XiangqiRulesTest`、`XiangqiPolicyTest`、`XiangqiAdjudicationTest` | 象棋三十二子、特殊走法、将军/将死/困毙、重复和棋、自然限着、认输、视图与策略 |
| qiluo-system | `AdventureRulesTest`、`AdventureServiceTest`、`AdventureValidatorTest` | 四剧本三章路径/多结局、意图裁决、幂等/CAS、任务恢复、生成结构校验、隐藏信息不投影 |
| qiluo-system | `GameServiceTest`、`GamePersistenceRegressionTest`、`GameServiceFixture` | 开局/动作/设置/放弃/回放、幂等、CAS、持久化回归 |
| qiluo-system | `SoloRegressionTest`、`MatchStoreSeatViewTest` | 单人路径行为不变；按请求者席位投影、`humans`/随机源/他人手牌不泄露 |
| qiluo-system | `RatingCalculatorTest`、`MatchSettlementTest`、`MultiplayerAllOfflineExpiryTest` | 成对 Elo 向量、整数零和、100 分托底、同阵营不转分；结算幂等/统计/流水；全员离线与单人/多人过期阈值 |
| qiluo-system | `DisconnectAdjudicationTest`、`MultiplayerMatchServiceImplTest`、`MatchmakingServiceTest`、`RoomServiceTest`、`LobbySessionServiceTest`、`LeaderboardServiceImplTest`、`HistoryServiceTest`、`GameCleanupOrderTest` | 掉线/双方掉线/≥3 人代管/3 次超时/AI 席位不三振；参与者与房间删除；配对锚点/抢占/请求者排除；房间准备/带入/房主转移/倒计时；会话阈值与排序；榜单排序/门槛/我的名次；历史分页/统计桶/冒险行；清理顺序 |
| qiluo-system | `FriendServiceTest`、`FriendFixture` | 好友/申请/邀请状态机、锁序与上限 200/100/100、有效邀请谓词与惰性清理、presence 优先级与阈值、搜索转义与截断（27 项） |
| qiluo-system | `AiJobServiceTest`、`AiBillingServiceTest`、`GameModelServiceTest` | 任务租约、迟到丢弃、额度预留/结算、模型配置投影/默认模型 |
| qiluo-system | `AutopilotServiceTest` | 托管开关快照与归属、人类席位托管回合与席位视角、接管取消并退还预留、迟到答案不落地、同回合重新托管限制、内置兜底人设 |
| qiluo-system | `GameMapperContractTest` | Mapper 契约/参数绑定 |
| qiluo-framework | `GameModelSecurityTest`、`ModelHttpTest`、`ModelDeadlineTest`、`AdventureModelHttpTest` | 凭证 AES-GCM/环境变量、源站/地址策略、SDK 协议/截断/重定向/超时、叙事生成与审核 schema |
| qiluo-admin | `GameHttpContractTest`、`AdventureHttpContractTest`、`GameCacheHeaderContractTest` | 真实 MVC + 安全链 + 权限表达式 + 严格 JSON + 异步响应 + 归属隔离；`/game/**` 的 `Cache-Control: no-store` |

运行：`mvn test`（全部）、`mvn -pl qiluo-system -am test`（模块）、`mvn package`（打包前自动跑）。2026-12-13 基线全量 953 项；2026-12-15 好友系统与安全补丁后实测全量 **47 个测试类 1041 项全部通过（0 失败 0 错误 0 跳过）**，含 `FriendServiceTest` 32 项、`RoomServiceTest` 16 项、`FriendMapperContractTest` 5 项、`GameHttpContractTest` 243 项（含好友 12 路由权限/严格 JSON/错误映射）、`GameCacheHeaderContractTest` 4 项（含好友路由 no-store）；安全审计 F1–F4 已由补丁轮修复（`deleteStaleInvites`、`lockInvite` 当前读、账号状态探测文案统一）。最终数量以实际 `mvn test` 输出为准。JaCoCo 报告生成在 `target/site/jacoco`（`report` goal 绑定 test 阶段）。

#### 8.2 前端（文件数与用例数以 `npm run test` 实际输出为准）

| 文件 | 覆盖重点 |
| --- | --- |
| `src/views/game/__tests__/useGameMatch.spec.ts` | 串行轮询、可见性、Abort、版本合并、AI 回合重试、设置/放弃、托管回合推进与立即接管 |
| `src/views/game/__tests__/usePolling.spec.ts` | 串行轮询、隐藏降频、429/423/网络退避至 15 秒、online 立即重试、停止与错误隔离 |
| `src/views/game/__tests__/useMatchSession.spec.ts` | 会话摘要排序、继续对局、轮到我/代管状态 |
| `src/views/game/__tests__/lobby.spec.ts` | 大厅列表、我的上下文恢复、建房/加入/房间号前导 0、匹配队列与取消 |
| `src/views/game/__tests__/room.spec.ts` | 房间成员/准备/带入、房主转移与解散、倒计时与取消自动开局、离线展示 |
| `src/views/game/__tests__/leaderboard.spec.ts` | 天梯/人机榜切换、我的名次与定级中、分页与空态 |
| `src/views/game/__tests__/history.spec.ts` | 结果/状态/模式筛选、服务端分页、冒险行分流、统计卡 |
| `src/views/game/__tests__/match.multi.spec.ts`、`match.multiPage.spec.ts` | 多人视图字段、按席位投影、`ai-turns` 代走、离线倒计时锚点、退出确认与接管 |
| `src/views/game/__tests__/cardHints.spec.ts` | 本地出牌提示（不替代服务端校验） |
| `src/views/game/__tests__/goInteractions.spec.ts` | 围棋棋盘投影与坐标、服务端合法落点直接提交、只读/在途边界、虚着与认输确认 |
| `src/views/game/__tests__/checkersBoard.spec.ts` | 中国跳棋星盘与国际跳棋木盘投影、沿服务端路径构建连跳草稿并一次提交、键盘焦点与草稿清理 |
| `src/views/game/__tests__/werewolfChat.spec.ts` | 狼人杀聊天流渲染、发言/投票/夜间行动提交、私密信息只展示 `you` 投影、回合与只读边界 |
| `src/views/game/__tests__/artPackA.spec.ts`、`artPackB.spec.ts` | Q 版席位头像主题与动效、棋盘材质语义变量、规则卡折叠；结算结果类型与文案、结算浮层与特效驱动、模型活动面板 |
| `tests/mock.service.spec.ts` | 模拟服务全部路由/场景/权限/额度 |
| `tests/mock.engine.spec.ts` | 模拟引擎三款规则/骰子/终局 |
| `tests/mock.plugin.spec.ts` | Vite 插件截断、请求上限、错误隔离、关闭清理 |
| `tests/mock.api.spec.ts` | 真实 Axios 拦截器 + 内存适配器：401/业务码/取消/错误文案 |
| `tests/mock.pages.spec.ts` | 挂载真实页面/路由/弹层：对局、记录、模型、监控 |
| `tests/mock.presentation.spec.ts` | DOM 交互/表单/筛选/确认框 |
| `tests/mock.monopoly.spec.ts` | 大富翁模拟地图、cent精度、交易、拍卖、债务、公开投影、幂等和回放 |
| `src/views/game/__tests__/monopolyInteractions.spec.ts` | SVG棋盘与地契、自由报价、多资产交易、只读/busy、救援和确认交互 |
| `src/views/game/__tests__/xiangqiInteractions.spec.ts` | 九乘十交点、翻转坐标、两阶段预选、键盘/Escape 边界、只读/认输 |
| `tests/mock.xiangqi.spec.ts` | 象棋模拟初始着法、特殊走法、将帅照面、认输与公开投影 |
| `src/views/game/__tests__/adventure.spec.ts`、`adventureApi.spec.ts` | 工坊校验、稳定命令、阅读器锁定、只读回顾、正文分页与 API 契约 |
| `tests/mock.adventure.spec.ts` | 冒险 mock 归属、幂等、版本、三章推进与正文游标 |
| `tests/mock.lobby.spec.ts` | 联机 mock 房间/匹配/排行/历史/会话、前导 0 房号、错误码与 `simulated` 标记 |
| `src/views/game/__tests__/friends.spec.ts` | 好友页总览/搜索四态/申请同意拒绝撤回/删除确认/接受邀请/邀请失效与占用/红点 store/`RoomInviteDialog`（13 项） |
| `tests/mock.friends.spec.ts` | 好友/邀请 12 端点 mock 状态机：搜索、四态、申请/同意/拒绝/撤回/删除、邀请全流程、presence、重置、401/上限常量（16 项） |
| `src/views/game/__tests__/apiErrorText.spec.ts` | `gameErrorText`：4xx 优先服务端 `response.data.msg`、silent、401/423 优先级（D1） |

运行：`npm run test`（配置 `src/views/game/__tests__/vitest.config.mjs`，include覆盖上述文件与 `tests/mock*.spec.ts`；默认 node 环境，页面/API 文件用 `@vitest-environment happy-dom`）。2026-12-13 基线全量 29 文件/641 项；2026-12-15 实测 **33 个测试文件 727 项全部通过**、`npm run type-check` EXIT=0（含 `friends.spec.ts` 13 项、`room.spec.ts` 13 项、`apiErrorText.spec.ts` 19 项、`tests/mock.friends.spec.ts`、`tests/mock.goCheckers.spec.ts`，mock 定向 300 项通过；`lobby.spec.ts` 3 处旧 Toast 断言已随 D1 去重更新）；`dev:mock` Playwright 走查：好友/邀请闭环 21/21、缺陷回归全部通过。最终数量以实际 `npm run test` 输出为准。`npm run test:e2e` 目前没有 Playwright 配置与 E2E 用例，不作为门禁。

#### 8.3 手工验收清单（UI/运行）

由于本环境不擅自启动服务，以下由用户手动执行：

1. `npm run type-check` 与 `npm run test` 通过；后端 `mvn test` 通过。
2. `npm run dev:mock` 打开 `/game/plaza`，可开局五款棋类、推进文字冒险内置章节、查看棋类回放；`mock-admin` 可访问模型/监控页。
3. 真实后端：admin 登录 → 创建智能体 → 五款棋类各开一局 → 观察 AI 回合/本地接管/额度不足场景 → 结束后回放；再从冒险工坊创建内置/私人故事，验证选项、自由行动、正文分页与放弃。
4. 普通玩家：分配 `game_player` 角色 → 只看到游戏空间，不看到模型管理/AI 监控；直接访问 `/system/gameModel` 应 403。
5. 模型安全：未配置 `game.ai.allowed-origins` 时保存模型/测试应被拒绝或本地接管；配置合法源站 + 凭证后可测试连通。
6. 限流：高频请求触发 429 验证码，通过后重试；触发 423 后限流页可见封禁并可解禁。
7. 大富翁：自由报价、多人交易、房荒、酒店缺屋拆售、第三次出狱救援、抵押继承连锁、原回合恢复、人类淘汰后观战费用提示；验证移动端、主题、只读回放及重复提交。
8. 中国象棋：执红/执黑、翻转、选子→预览→确认、吃子/将军/将死/困毙/认输、重复和棋、自然限着、模型不可用时本地接管；核对手机端点选不被 3D 装饰遮挡。
9. 文字冒险：四套剧本各到至少一个结局；私人世界无模型时明确失败；选项与自由行动不重复扣费；刷新/回看不产生调用；审核失败不展示正文；记录页能区分棋类回放与冒险阅读。
10. AI 托管：对局页开启托管并选择代打智能体 → 轮到本人时自动创建托管回合，动作记录带「托管」且对手席位不受影响；托管任务在途点「立即接管」→ 任务立即取消、不落子、额度预留退还，可手动走完该回合；同一回合再次开启被拒并给出说明，下一回合可重新开启；托管中切换浏览器标签页或离开对局后不再产生新的模型调用。
11. 好友与邀请（先导入 `qiluo.sql` 并分配 `game_player` 角色；mock 模式免后端）：mock-player 搜索并申请 mock-admin → 对方侧栏/大厅红点 +1、同意后双方好友出现 → 建房发邀请、对方接受入房（新成员加入重置其他非房主准备）→ 已在匹配/他房时接受被 409 拒且邀请保留 → 删除好友后双方申请与互发邀请消失；409 业务错误显示服务端中文而非 `Request failed with status code`。

#### 8.4 中国象棋/文字冒险实现记录（2026-10-30）

- 后端 `mvn test`：BUILD SUCCESS；`qiluo-system` 385 项、`qiluo-framework` 90 项、`qiluo-admin` 151 项，合计 626 项，0 失败。包含象棋 66 项、冒险 71 项、叙事 HTTP 契约 40 项。
- 前端 `npm run type-check` 通过；`npm run test` 15 个文件、403 项全部通过（象棋交互 23 项、象棋模拟 8 项、冒险 45 项、混合记录 2 项）。
- 交付前修正：复杂重复局面原先进入 `ADJUDICATION_REQUIRED` 且无解除入口，已改为明确的三次重复和棋/长将判负，并补 66 项象棋测试；同步修复象棋 Escape 事件冒泡到沉浸模式的问题。
- 未完成：真实后端联通、真实模型生成/审核、MySQL 迁移执行、真实浏览器端到端、长局存储增长与移动设备触控；`qiluo.sql` 仍只是静态文件，部署须用户明确授权并在新库执行。
- 合规：实现包含输入/输出审核边界和正文来源标识，但未接入实名防沉迷、出版审批或生成合成内容标识，不能据此宣称可公开运营。

#### 8.5 AI 托管实现记录（2026-12-13，历史基线）

> 本节记录 AI 托管单独交付时的基线；当前全量计数见 8.6。

- 范围：按纯前端参考版「局内 AI 托管」移植到前后端架构，全部权威在后端；不新增数据表、菜单或权限字符（复用 `game:match:play`），无需执行任何 SQL 迁移。
- 后端 `mvn test`：BUILD SUCCESS；`qiluo-system` 484 项、`qiluo-framework` 92 项、`qiluo-admin` 189 项，合计 765 项，0 失败。本次新增 29 项（`AutopilotServiceTest` 12、HTTP 契约 14、Mapper 契约 1、模型固定指令 2）。
- 前端 `npm run type-check` 通过；`npm run test` 20 个文件、529 项全部通过（本次新增 9 项：组合式逻辑 5、模拟服务 4）。日志中的 `ECONNREFUSED 127.0.0.1:3000` 来自既有页面用例，单独运行 `mock.presentation`/`mock.pages` 同样出现，与本次改动无关。
- 与参考版的差异：参考版支持“关闭后同一回合立即重新托管”；本版因 `uk_job_turn(match,version,seat)` 每回合每席位只能有一条任务，被接管取消的回合必须手动完成，之后才能重新开启（服务端 409，前端按钮禁用并说明）。不通过重开旧行或删除任务绕过，以保持审计与计费干净。
- 设计取舍：托管回合仍由可见页面逐回合请求（与“绝不自动开始下一回合”的既有约束一致），服务端不在后台自动续回合；托管状态存 `game_match.payload`，不引入缓存或新表。
- 未完成：真实后端 + MySQL 联通、真实模型下的托管对局、真实浏览器端到端与多标签页并发开关；由用户按 8.3 第 10 条手动验收。

#### 8.6 联机/排行榜/历史/会话实现记录（2026-12-13）

- 范围：联机大厅（房间/匹配）、多人对局（参与者表 + 请求者席位投影 + 掉线裁决）、成对 Elo 天梯与人机榜、分页历史与统计、在线会话。新增 7 张表、9 个配置键、3 个菜单、17 个端点，不新增权限字符。
- 后端 `mvn test`：BUILD SUCCESS；`qiluo-system` 625 项、`qiluo-framework` 92 项、`qiluo-admin` 236 项，合计 **953 项，0 失败 0 错误**。
- 前端 `npm run type-check` EXIT=0；`npm run test` **29 个文件、641 项全部通过**。
- SQL：原四个增量脚本已合并入 `qiluo.sql` 并移除，以当前单一 `qiluo.sql` 为准。
- 文档：README/AGENTS/wiki/openapi 已同步；残留 `CacheConstants.GAME_SESSION_KEY` 常量无读者（可清理）。
- 已知限制：狼人杀多人未开放（US-18 夜间投影）；无回合超时判负/观战切换/踢人/聊天/密码/赛季衰减；无 `game_player` 的邀请者 404；同 IP 多账号可能触发分层限流；6 位房号可枚举；`hostedSteps`/回放只统计最近 100 步；历史只保留 90 天而统计不受影响。
- 未完成：真实浏览器多账号联机、后台节流下的心跳间隔、真实掉线判负、长局性能与大富翁多人节奏，需按 8.3 由用户手动验收；SQL 未在用户授权前重复执行。

#### 8.7 好友系统与 dev:mock 实现记录（2026-12-15）

- 范围：好友申请—同意/玩家搜索/房间邀请（发送/撤回/接受/拒绝）/红点（12 端点、3 表、1 菜单、0 新权限字符、0 新配置键）+ `dev:mock` 修复与好友模拟；`qiluo.sql` 升为 33 表一体化脚本；`game-openapi.yaml` 1.6.0（+12 路径、+11 schema）。
- 验证记录：后端全量 47 类 1041 项通过（含 `FriendServiceTest` 32、`RoomServiceTest` 16、`FriendMapperContractTest` 5、`GameHttpContractTest` 243、`GameCacheHeaderContractTest` 4 等）；前端 `npm run type-check` 通过、`npm run test` 33 文件 727 项通过（含 `friends.spec.ts` 13、`room.spec.ts` 13、`apiErrorText.spec.ts` 19 等）；`dev:mock` 页面走查覆盖好友/邀请闭环与回归。
- 安全与已知项：好友写操作统一锁序、有效邀请谓词、`deleteStaleInvites` 失效邀请清理、`lockInvite` 锁后当前读、不存在 id 不加锁；仅持 `game:match:play` 的自定义角色读好友端点会 403，搜索覆盖全部启用账号；SQL 仅静态核对，未在已有库执行。

#### 8.8 游戏空间几何美学与回放手动暂停（2026-12-16）

- 视觉：移除旧 `IsoScape.vue`，新增 `qiluo-ui/src/components/game/GeoScape.vue`（12 个确定性几何构图变体：广场/五子棋/象棋/围棋/中国跳棋/国际跳棋/飞行棋/斗地主/大富翁/狼人杀/冒险/历史回放）；统一游戏空间圆角标尺（6/8/14/999px）；`board-material.scss` 增加 `--bt-face-tinted` 场景色调与各游戏几何强调色（五子棋暖木、象棋宣纸朱砂、围棋素纸墨色、跳棋青蓝、飞行棋晴空、斗地主暖红、大富翁海湾青绿、狼人杀夜蓝、冒险晨雾金蓝）。
- 棋盘细节：五子棋角部扇形/虚线内框/星位光环；象棋河界徽记/菱形/回纹折角；围棋星轨同心环与几何棋子罐；中国跳棋阵营凸包着色/星盘辐条；国际跳棋主题自适应棋子与王冠；飞行棋虚线机场/圆角航格/双环起点/圆形终点；大富翁蓝图网格与同心圆环；斗地主/狼人杀/冒险同步色调。
- 历史回放：`history/index.vue` 增加独立「暂停」按钮、播放状态（待播放/播放中/已暂停/已到结尾）、播放按钮文案（自动播放/播放中/继续播放/重新播放）、空格键切换播放/暂停；拖动进度/点击时间线/上一步/下一步立即暂停。新增 `mock.pages.spec.ts` 手动暂停测试；前端 43 文件 718 用例通过，`npm run build` 通过。
- 凭证与提交约定：`application.yml` 中数据库密码与 JWT 密钥仅使用环境变量占位符；不得提交真实密钥、个人凭证或内部资料。
- 文档：`qiluo/README.md` 已同步游戏空间视觉与回放手动暂停。

---

## 附：关键数字速查（2026-10-30 核对；2026-12-13 更新联机、规则引擎、测试与契约行；2026-12-15 更新好友系统）

| 项 | 数量 |
| --- | --- |
| Maven 模块 | 4（common/framework/system/admin）+ qiluo-ui |
| REST Controller | 29（另 1 个 GameExceptionAdvice） |
| 系统 Service 接口/实现 | 15 / 15 |
| 游戏服务类 | 20（对局/叙事/大厅/排行/历史/会话/结算/好友，含 AdventureServiceImpl/AdventureStore/AdventureJobService/FriendServiceImpl；不含规则引擎与常量类） |
| 规则引擎 | 8（五子棋/斗地主/飞行棋/大富翁/中国象棋/围棋/跳棋/狼人杀）+ 文字冒险叙事子系统 |
| Mapper 接口/XML | 21 / 21（系统 17 + 游戏 4：GameMapper/LobbyMapper/MatchPlayerMapper/FriendMapper） |
| 数据表 | 33（基础 15 + 游戏 18） |
| 路由页面 / .vue | 35 / 39 |
| Pinia store | 8 |
| 前端 API 模块 | 9 |
| 后端测试文件 / 执行项 | 以 `mvn test` 实际输出为准（2026-12-13 基线 48 / 953；好友增补见 8.7） |
| 前端测试文件 / 执行项 | 以 `npm run test` 实际输出为准（2026-12-13 基线 29 / 641；好友增补见 8.7） |
| SQL 行数 | qiluo.sql 958（33 表一体化，唯一 SQL；原四个增量脚本已合并移除） |
| 游戏契约 | game-openapi.yaml 1815 行、52 条路径、84 个 schema（v1.6.0）；包含八款棋类、文字冒险、AI 托管、联机/排行/历史/会话 17 个端点与好友/房间邀请 12 个端点 |
