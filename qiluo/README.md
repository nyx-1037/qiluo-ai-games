# 七洛管理系统轻量框架（qiluo）

## 项目简介

七洛（qiluo）是一个轻量级管理系统框架：保留 RBAC 权限模型、动态菜单路由、操作/登录日志、字典与参数配置、文件上传等核心能力，不含代码生成、定时任务、部门岗位、数据权限、多数据源、服务器监控等重型模块，适合作为中小型管理系统的精简起点。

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

1. **建库导库**：创建 MySQL 数据库（5.7 / 8.0 均可），执行根目录 `sql/qiluo.sql` 一条脚本完成全部建表与初始化数据（RBAC、通知公告、分层限流、数据清理、数据大屏均已内置，无需其他脚本）
2. **修改配置**：编辑 `qiluo-admin/src/main/resources/application.yml`
   - `spring.datasource`：修改 `url`（库名）、`username`、`password`
   - `spring.data.redis`：修改 `host`、`port`、`password`
3. **后端打包**：项目根目录执行 `mvn package`，产物为 `qiluo-admin/target/qiluo-admin.jar`，运行 `java -jar qiluo-admin/target/qiluo-admin.jar`（或 IDE 直接启动 `QiluoApplication`），默认端口 `8080`
4. **前端启动**：`qiluo-ui` 目录执行 `npm i && npm run dev`，访问 `http://localhost:5173`；开发环境 `.env.development` 中 `VITE_APP_BASE_API=/dev-api`，由 vite 代理到 `http://localhost:8080`（转发时自动去掉前缀）
5. **前端生产构建**：`npm run build`（先 `vue-tsc` 类型检查再 vite 构建），产物在 `qiluo-ui/dist`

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
