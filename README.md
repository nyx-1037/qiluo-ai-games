# 七洛 AI 游戏（qiluo）

> 规则驱动 · 模型协作 · 全程可回放 —— 轻量管理系统 + AI 游戏平台

七洛（qiluo）是一个基于 Spring Boot 3 + Vue 3 的全栈项目：既保留 RBAC、动态菜单路由、日志、字典参数、通知公告、对象存储、分层限流与数据清理等轻量管理系统能力，又内置一套**服务端权威的 AI 游戏子系统**。

## 特性亮点

- **八款规则游戏**：五子棋、斗地主、飞行棋、大富翁、中国象棋、围棋、跳棋（中国跳棋 / 国际跳棋）与 AI 狼人杀；合法动作、手牌、骰子、随机源与胜负全部由服务端规则引擎裁决。
- **AI 决策与生成分离**：规则引擎生成合法候选，文本模型输出公开摘要与倾向，System One 决策协议在候选中选择 `actionId` 并给出概率与置信度，最后经引擎复核；模型不可用、额度不足或输出非法时自动回落本地策略 `chooseLocal`。
- **受控模型网关与额度账本**：一次调用一次真实请求（无隐式重试、无流式、无工具调用），出站域名白名单，凭证仅支持环境变量引用或 AES-GCM 密文，配套每日额度、RPM、并发上限与 AI 调用监控。
- **文字冒险**：四套原创三章剧本与自定义私人世界观，先裁决再生成、独立审核、正文分块存储，阅读与回放不产生模型费用。
- **联机与社交**：联机大厅、房间（6 位房间号 / 公开私有 / 准备与自动开局倒计时）、匹配队列、分游戏天梯与人机排行榜、历史筛选、跨设备续局、好友申请与房间邀请。
- **可回放与几何美学界面**：完整事件回放（自动播放 / 手动暂停 / 步进 / 倍速）、统一圆角标尺、确定性 SVG 几何背景、分层虚拟形象、三套棋盘材质与深浅主题。

## 界面预览

![游戏广场](qiluo/docs/screenshots/plaza.png)

| 五子棋 | 中国象棋 | 围棋 |
| :---: | :---: | :---: |
| ![五子棋](qiluo/docs/screenshots/play-gomoku.png) | ![中国象棋](qiluo/docs/screenshots/play-xiangqi.png) | ![围棋](qiluo/docs/screenshots/play-go.png) |
| **斗地主** | **大富翁** | **AI 狼人杀** |
| ![斗地主](qiluo/docs/screenshots/play-doudizhu.png) | ![大富翁](qiluo/docs/screenshots/play-monopoly.png) | ![AI 狼人杀](qiluo/docs/screenshots/detail-werewolf.png) |
| **文字冒险** | **联机大厅** | **好友** |
| ![文字冒险](qiluo/docs/screenshots/adventure-play.png) | ![联机大厅](qiluo/docs/screenshots/lobby.png) | ![好友](qiluo/docs/screenshots/friends.png) |

> 截图取自 `npm run dev:mock` 本地模拟模式，画面中的“模拟 / simulated”为演示数据标识。更多界面（中国跳棋、国际跳棋、飞行棋、对局回放、房间、排行榜、设置等）见 [完整文档](qiluo/README.md#界面预览)。

## 快速开始

```bash
# 1. 初始化数据库（仅用于全新空库；sql/qiluo.sql 含 DROP TABLE，切勿在已有数据上重跑）
mysql -uroot -p -e "CREATE DATABASE IF NOT EXISTS qiluo_ai_games_db DEFAULT CHARACTER SET utf8mb4 COLLATE utf8mb4_general_ci"
mysql -uroot -p qiluo_ai_games_db < qiluo/sql/qiluo.sql

# 2. 配置必填环境变量（缺失时后端拒绝启动）
export QILUO_DB_PASSWORD=...
export QILUO_TOKEN_SECRET=...

# 3. 启动后端（默认端口 8080）
cd qiluo && mvn package && java -jar qiluo-admin/target/qiluo-admin.jar

# 4. 启动前端（另开终端，访问 http://localhost:5173）
cd qiluo-ui && npm i && npm run dev

# 或仅启动本地模拟模式（无需后端 / 数据库 / 模型，演示账号 mock-player / mock-admin，登录页已预填演示密码）
cd qiluo-ui && npm run dev:mock
```

默认管理员账号 `admin / admin123`（初始密码由 `qiluo/sql/qiluo.sql` 初始化，仅用于初始环境，首次登录后请立即修改密码）；普通用户需由管理员分配 `game_player` 角色。完整环境变量、模型出站与凭证配置、模型管理说明见 [qiluo/README.md](qiluo/README.md)。

## 文档与资源

- [完整说明（qiluo/README.md）](qiluo/README.md)：功能细节、规则版本、模块结构、部署、测试、已知限制与扩展指引
- [项目知识库（wiki.md）](wiki.md)：架构、源码路径索引与深度实现说明
- [开发规则（AGENTS.md）](AGENTS.md)：模块边界、核心约束与编码约定
- [数据库初始化脚本（sql/qiluo.sql）](qiluo/sql/qiluo.sql)：33 张表（15 张 `sys_*` + 18 张 `game_*`）、全部菜单、`game_player` 授权与 12 个游戏配置键
- [游戏接口契约（sql/game-openapi.yaml）](qiluo/sql/game-openapi.yaml)
- [开源许可证（MIT）](LICENSE)

## 许可证

本项目基于 [MIT License](LICENSE) 开源，版权归 nyx-1037/qiluo 所有。
