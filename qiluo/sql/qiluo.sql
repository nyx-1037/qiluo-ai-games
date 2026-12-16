-- ----------------------------
-- 七洛管理系统 + AI 游戏子系统 数据库初始化脚本（一体化：全新库单脚本执行即完成全部安装）
-- 内容：共 33 张表 —— 15 张 sys_* 基础表（RBAC/动态菜单/日志/字典/参数/公告/对象存储/文件/限流日志）
--       + 18 张 game_* 游戏表（含文字冒险正文、联机房间/匹配/参与者、天梯统计/流水、好友关系/申请/房间邀请）。
-- 数据：admin 账号（admin/admin123）、角色（admin/common/game_player）、全部菜单及游戏空间子菜单与按钮、
--       角色-菜单授权、字典、种子公告、对象存储配置、sys_config（含 12 个游戏相关键与 sys.site.* 站点名）。
-- 等价性：最终结构与数据等价于「旧 qiluo.sql → upgrade_ai_game.sql → upgrade_adventure.sql → upgrade_lobby.sql → upgrade_friends.sql」；
--       game_ai_job 已直接建成升级后的最终形态（含 kind/request_key、seat 可空、uk_job_request）；
--       game_player 角色创建但不自动分配给任何用户；已有库升级请按上述顺序执行四个 upgrade 脚本。
-- 注意：本脚本含 DROP TABLE，仅用于全新空库安装，严禁在已有数据的库上重跑（会清空全部数据）。
-- 拆除：部门/岗位/定时任务/代码生成；内置：RBAC 与动态菜单、通知公告（含已读跟踪）、
--       文件上传与对象存储、分层限流、数据清理、数据大屏菜单、AI 游戏子系统与好友系统
-- 适用：MySQL 5.7 / 8.0，InnoDB，utf8mb4
-- ----------------------------

-- ----------------------------
-- 1、用户信息表
-- ----------------------------
drop table if exists sys_user;
create table sys_user (
  user_id           bigint(20)      not null auto_increment    comment '用户ID',
  dept_id           bigint(20)      default null               comment '部门ID（预留，可空）',
  user_name         varchar(30)     not null                   comment '用户账号',
  nick_name         varchar(30)     not null                   comment '用户昵称',
  user_type         varchar(2)      default '00'               comment '用户类型（00系统用户）',
  email             varchar(50)     default ''                 comment '用户邮箱',
  phonenumber       varchar(11)     default ''                 comment '手机号码',
  sex               char(1)         default '0'                comment '用户性别（0男 1女 2未知）',
  avatar            varchar(100)    default ''                 comment '头像地址',
  password          varchar(100)    default ''                 comment '密码',
  status            char(1)         default '0'                comment '账号状态（0正常 1停用）',
  del_flag          char(1)         default '0'                comment '删除标志（0代表存在 2代表删除）',
  login_ip          varchar(128)    default ''                 comment '最后登录IP',
  login_date        datetime                                   comment '最后登录时间',
  pwd_update_date   datetime                                   comment '密码最后更新时间',
  create_by         varchar(64)     default ''                 comment '创建者',
  create_time       datetime                                   comment '创建时间',
  update_by         varchar(64)     default ''                 comment '更新者',
  update_time       datetime                                   comment '更新时间',
  remark            varchar(500)    default null               comment '备注',
  primary key (user_id),
  key idx_dept_id (dept_id)
) engine=innodb auto_increment=100 comment = '用户信息表';

-- ----------------------------
-- 初始化-用户信息表数据
-- ----------------------------
insert into sys_user values(1, null, 'admin', '七洛', '00', 'admin@example.com', '15888888888', '1', '', '$2a$10$7JB720yubVSZvUI0rEqK/.VqGOZTH.ulu33dHOiBE8ByOhJIrdAu2', '0', '0', '127.0.0.1', sysdate(), sysdate(), 'admin', sysdate(), '', null, '七洛');


-- ----------------------------
-- 2、角色信息表（轻量版：已拆除数据范围与部门树关联列）
-- ----------------------------
drop table if exists sys_role;
create table sys_role (
  role_id              bigint(20)      not null auto_increment    comment '角色ID',
  role_name            varchar(30)     not null                   comment '角色名称',
  role_key             varchar(100)    not null                   comment '角色权限字符串',
  role_sort            int(4)          not null                   comment '显示顺序',
  menu_check_strictly  tinyint(1)      default 1                  comment '菜单树选择项是否关联显示',
  status               char(1)         not null                   comment '角色状态（0正常 1停用）',
  del_flag             char(1)         default '0'                comment '删除标志（0代表存在 2代表删除）',
  create_by            varchar(64)     default ''                 comment '创建者',
  create_time          datetime                                   comment '创建时间',
  update_by            varchar(64)     default ''                 comment '更新者',
  update_time          datetime                                   comment '更新时间',
  remark               varchar(500)    default null               comment '备注',
  primary key (role_id)
) engine=innodb auto_increment=100 comment = '角色信息表';

-- ----------------------------
-- 初始化-角色信息表数据
-- ----------------------------
insert into sys_role values('1', '超级管理员', 'admin',  1, 1, '0', '0', 'admin', sysdate(), '', null, '超级管理员');
insert into sys_role values('2', '普通角色',   'common', 2, 1, '0', '0', 'admin', sysdate(), '', null, '普通角色');


-- ----------------------------
-- 3、菜单权限表
-- ----------------------------
drop table if exists sys_menu;
create table sys_menu (
  menu_id           bigint(20)      not null auto_increment    comment '菜单ID',
  menu_name         varchar(50)     not null                   comment '菜单名称',
  parent_id         bigint(20)      default 0                  comment '父菜单ID',
  order_num         int(4)          default 0                  comment '显示顺序',
  path              varchar(200)    default ''                 comment '路由地址',
  component         varchar(255)    default null               comment '组件路径',
  query             varchar(255)    default null               comment '路由参数',
  route_name        varchar(50)     default ''                 comment '路由名称',
  is_frame          int(1)          default 1                  comment '是否为外链（0是 1否）',
  is_cache          int(1)          default 0                  comment '是否缓存（0缓存 1不缓存）',
  menu_type         char(1)         default ''                 comment '菜单类型（M目录 C菜单 F按钮）',
  visible           char(1)         default 0                  comment '菜单状态（0显示 1隐藏）',
  status            char(1)         default 0                  comment '菜单状态（0正常 1停用）',
  perms             varchar(100)    default null               comment '权限标识',
  icon              varchar(100)    default '#'                comment '菜单图标',
  create_by         varchar(64)     default ''                 comment '创建者',
  create_time       datetime                                   comment '创建时间',
  update_by         varchar(64)     default ''                 comment '更新者',
  update_time       datetime                                   comment '更新时间',
  remark            varchar(500)    default ''                 comment '备注',
  primary key (menu_id)
) engine=innodb auto_increment=2030 comment = '菜单权限表';

-- ----------------------------
-- 初始化-菜单信息表数据
-- ----------------------------
-- 一级菜单
insert into sys_menu values('1', '系统管理', '0', '1', 'system',           null, '', '', 1, 0, 'M', '0', '0', '', 'system',   'admin', sysdate(), '', null, '系统管理目录');
insert into sys_menu values('2', '系统监控', '0', '2', 'monitor',          null, '', '', 1, 0, 'M', '0', '0', '', 'monitor',  'admin', sysdate(), '', null, '系统监控目录');
insert into sys_menu values('4', '七洛官网', '0', '4', 'http://qiluo.vip', null, '', '', 0, 0, 'M', '0', '0', '', 'guide',    'admin', sysdate(), '', null, '七洛官网地址');
insert into sys_menu values('2026', '配置中心', '0', '5', 'configcenter', null, '', '', 1, 0, 'M', '0', '0', '', 'configcenter', 'admin', sysdate(), '', null, '配置中心目录（访问限流等参数页）');
-- 二级菜单（系统管理）
insert into sys_menu values('2022', '数据大屏', '1', '1', 'screen', 'system/screen/index', '', '', 1, 0, 'C', '0', '0', 'system:screen:list', 'screen', 'admin', sysdate(), '', null, '数据大屏菜单（运营级统计）');
insert into sys_menu values('100',  '用户管理', '1',   '2', 'user',       'system/user/index',        '', '', 1, 0, 'C', '0', '0', 'system:user:list',        'user',          'admin', sysdate(), '', null, '用户管理菜单');
insert into sys_menu values('101',  '角色管理', '1',   '3', 'role',       'system/role/index',        '', '', 1, 0, 'C', '0', '0', 'system:role:list',        'peoples',       'admin', sysdate(), '', null, '角色管理菜单');
insert into sys_menu values('102',  '菜单管理', '1',   '4', 'menu',       'system/menu/index',        '', '', 1, 0, 'C', '0', '0', 'system:menu:list',        'tree-table',    'admin', sysdate(), '', null, '菜单管理菜单');
insert into sys_menu values('105',  '字典管理', '1',   '5', 'dict',       'system/dict/index',        '', '', 1, 0, 'C', '0', '0', 'system:dict:list',        'dict',          'admin', sysdate(), '', null, '字典管理菜单');
insert into sys_menu values('106',  '参数设置', '1',   '6', 'config',     'system/config/index',      '', '', 1, 0, 'C', '0', '0', 'system:config:list',      'edit',          'admin', sysdate(), '', null, '参数设置菜单');
insert into sys_menu values('107',  '通知公告', '1',   '7', 'notice',     'system/notice/index',      '', '', 1, 0, 'C', '0', '0', 'system:notice:list',      'message',       'admin', sysdate(), '', null, '通知公告菜单');
insert into sys_menu values('108',  '日志管理', '1',   '8', 'log',        '',                         '', '', 1, 0, 'M', '0', '0', '',                        'log',           'admin', sysdate(), '', null, '日志管理菜单');
insert into sys_menu values('2000', '文件管理', '1', '9', 'file',      'system/file/index',        '', '', 1, 0, 'C', '0', '0', 'system:file:list',        'upload',        'admin', sysdate(), '', null, '文件管理菜单');
insert into sys_menu values('2005', '存储配置', '1', '10', 'oss',       'system/oss/index',         '', '', 1, 0, 'C', '0', '0', 'system:oss:list',         'server',        'admin', sysdate(), '', null, '存储配置菜单');
-- 二级菜单（系统监控）
insert into sys_menu values('109',  '在线用户', '2',   '1', 'online',     'monitor/online/index',     '', '', 1, 0, 'C', '0', '0', 'monitor:online:list',     'online',        'admin', sysdate(), '', null, '在线用户菜单');
insert into sys_menu values('2019', '数据清理', '2', '3', 'cleanup', 'monitor/cleanup/index', '', '', 1, 0, 'C', '0', '0', 'monitor:cleanup:list', 'log', 'admin', sysdate(), '', null, '数据清理菜单（库表体量与日志清理）');
insert into sys_menu values('113',  '缓存监控', '2',   '5', 'cache',      'monitor/cache/index',      '', '', 1, 0, 'C', '0', '0', 'monitor:cache:list',      'redis',         'admin', sysdate(), '', null, '缓存监控菜单');
insert into sys_menu values('114',  '缓存列表', '2',   '6', 'cacheList',  'monitor/cache/list',       '', '', 1, 0, 'C', '0', '0', 'monitor:cache:list',      'redis-list',    'admin', sysdate(), '', null, '缓存列表菜单');
-- 二级菜单（配置中心）
insert into sys_menu values('2023', '访问限流', '2026', '1', 'ratelimit', 'monitor/ratelimit/index', '', '', 1, 0, 'C', '0', '0', 'monitor:ratelimit:list', 'log', 'admin', sysdate(), '', null, '分层限流管控（角色每分钟请求数、IP 黑白名单、验证码/封禁阈值、封禁解禁、限流日志）');
-- 三级菜单（日志管理）
insert into sys_menu values('500',  '操作日志', '108', '1', 'operlog',    'monitor/operlog/index',    '', '', 1, 0, 'C', '0', '0', 'monitor:operlog:list',    'form',          'admin', sysdate(), '', null, '操作日志菜单');
insert into sys_menu values('501',  '登录日志', '108', '2', 'logininfor', 'monitor/logininfor/index', '', '', 1, 0, 'C', '0', '0', 'monitor:logininfor:list', 'logininfor',    'admin', sysdate(), '', null, '登录日志菜单');
-- 用户管理按钮
insert into sys_menu values('1000', '用户查询', '100', '1',  '', '', '', '', 1, 0, 'F', '0', '0', 'system:user:query',          '#', 'admin', sysdate(), '', null, '');
insert into sys_menu values('1001', '用户新增', '100', '2',  '', '', '', '', 1, 0, 'F', '0', '0', 'system:user:add',            '#', 'admin', sysdate(), '', null, '');
insert into sys_menu values('1002', '用户修改', '100', '3',  '', '', '', '', 1, 0, 'F', '0', '0', 'system:user:edit',           '#', 'admin', sysdate(), '', null, '');
insert into sys_menu values('1003', '用户删除', '100', '4',  '', '', '', '', 1, 0, 'F', '0', '0', 'system:user:remove',         '#', 'admin', sysdate(), '', null, '');
insert into sys_menu values('1004', '用户导出', '100', '5',  '', '', '', '', 1, 0, 'F', '0', '0', 'system:user:export',         '#', 'admin', sysdate(), '', null, '');
insert into sys_menu values('1005', '用户导入', '100', '6',  '', '', '', '', 1, 0, 'F', '0', '0', 'system:user:import',         '#', 'admin', sysdate(), '', null, '');
insert into sys_menu values('1006', '重置密码', '100', '7',  '', '', '', '', 1, 0, 'F', '0', '0', 'system:user:resetPwd',       '#', 'admin', sysdate(), '', null, '');
-- 角色管理按钮
insert into sys_menu values('1007', '角色查询', '101', '1',  '', '', '', '', 1, 0, 'F', '0', '0', 'system:role:query',          '#', 'admin', sysdate(), '', null, '');
insert into sys_menu values('1008', '角色新增', '101', '2',  '', '', '', '', 1, 0, 'F', '0', '0', 'system:role:add',            '#', 'admin', sysdate(), '', null, '');
insert into sys_menu values('1009', '角色修改', '101', '3',  '', '', '', '', 1, 0, 'F', '0', '0', 'system:role:edit',           '#', 'admin', sysdate(), '', null, '');
insert into sys_menu values('1010', '角色删除', '101', '4',  '', '', '', '', 1, 0, 'F', '0', '0', 'system:role:remove',         '#', 'admin', sysdate(), '', null, '');
insert into sys_menu values('1011', '角色导出', '101', '5',  '', '', '', '', 1, 0, 'F', '0', '0', 'system:role:export',         '#', 'admin', sysdate(), '', null, '');
-- 菜单管理按钮
insert into sys_menu values('1012', '菜单查询', '102', '1',  '', '', '', '', 1, 0, 'F', '0', '0', 'system:menu:query',          '#', 'admin', sysdate(), '', null, '');
insert into sys_menu values('1013', '菜单新增', '102', '2',  '', '', '', '', 1, 0, 'F', '0', '0', 'system:menu:add',            '#', 'admin', sysdate(), '', null, '');
insert into sys_menu values('1014', '菜单修改', '102', '3',  '', '', '', '', 1, 0, 'F', '0', '0', 'system:menu:edit',           '#', 'admin', sysdate(), '', null, '');
insert into sys_menu values('1015', '菜单删除', '102', '4',  '', '', '', '', 1, 0, 'F', '0', '0', 'system:menu:remove',         '#', 'admin', sysdate(), '', null, '');
-- 字典管理按钮
insert into sys_menu values('1025', '字典查询', '105', '1', '#', '', '', '', 1, 0, 'F', '0', '0', 'system:dict:query',          '#', 'admin', sysdate(), '', null, '');
insert into sys_menu values('1026', '字典新增', '105', '2', '#', '', '', '', 1, 0, 'F', '0', '0', 'system:dict:add',            '#', 'admin', sysdate(), '', null, '');
insert into sys_menu values('1027', '字典修改', '105', '3', '#', '', '', '', 1, 0, 'F', '0', '0', 'system:dict:edit',           '#', 'admin', sysdate(), '', null, '');
insert into sys_menu values('1028', '字典删除', '105', '4', '#', '', '', '', 1, 0, 'F', '0', '0', 'system:dict:remove',         '#', 'admin', sysdate(), '', null, '');
insert into sys_menu values('1029', '字典导出', '105', '5', '#', '', '', '', 1, 0, 'F', '0', '0', 'system:dict:export',         '#', 'admin', sysdate(), '', null, '');
-- 参数设置按钮
insert into sys_menu values('1030', '参数查询', '106', '1', '#', '', '', '', 1, 0, 'F', '0', '0', 'system:config:query',        '#', 'admin', sysdate(), '', null, '');
insert into sys_menu values('1031', '参数新增', '106', '2', '#', '', '', '', 1, 0, 'F', '0', '0', 'system:config:add',          '#', 'admin', sysdate(), '', null, '');
insert into sys_menu values('1032', '参数修改', '106', '3', '#', '', '', '', 1, 0, 'F', '0', '0', 'system:config:edit',         '#', 'admin', sysdate(), '', null, '');
insert into sys_menu values('1033', '参数删除', '106', '4', '#', '', '', '', 1, 0, 'F', '0', '0', 'system:config:remove',       '#', 'admin', sysdate(), '', null, '');
insert into sys_menu values('1034', '参数导出', '106', '5', '#', '', '', '', 1, 0, 'F', '0', '0', 'system:config:export',       '#', 'admin', sysdate(), '', null, '');
-- 通知公告按钮
insert into sys_menu values('1035', '公告查询', '107', '1', '#', '', '', '', 1, 0, 'F', '0', '0', 'system:notice:query',  '#', 'admin', sysdate(), '', null, '');
insert into sys_menu values('1036', '公告新增', '107', '2', '#', '', '', '', 1, 0, 'F', '0', '0', 'system:notice:add',    '#', 'admin', sysdate(), '', null, '');
insert into sys_menu values('1037', '公告修改', '107', '3', '#', '', '', '', 1, 0, 'F', '0', '0', 'system:notice:edit',   '#', 'admin', sysdate(), '', null, '');
insert into sys_menu values('1038', '公告删除', '107', '4', '#', '', '', '', 1, 0, 'F', '0', '0', 'system:notice:remove', '#', 'admin', sysdate(), '', null, '');
-- 操作日志按钮
insert into sys_menu values('1039', '操作查询', '500', '1', '#', '', '', '', 1, 0, 'F', '0', '0', 'monitor:operlog:query',      '#', 'admin', sysdate(), '', null, '');
insert into sys_menu values('1040', '操作删除', '500', '2', '#', '', '', '', 1, 0, 'F', '0', '0', 'monitor:operlog:remove',     '#', 'admin', sysdate(), '', null, '');
insert into sys_menu values('1041', '日志导出', '500', '3', '#', '', '', '', 1, 0, 'F', '0', '0', 'monitor:operlog:export',     '#', 'admin', sysdate(), '', null, '');
-- 登录日志按钮
insert into sys_menu values('1042', '登录查询', '501', '1', '#', '', '', '', 1, 0, 'F', '0', '0', 'monitor:logininfor:query',   '#', 'admin', sysdate(), '', null, '');
insert into sys_menu values('1043', '登录删除', '501', '2', '#', '', '', '', 1, 0, 'F', '0', '0', 'monitor:logininfor:remove',  '#', 'admin', sysdate(), '', null, '');
insert into sys_menu values('1044', '日志导出', '501', '3', '#', '', '', '', 1, 0, 'F', '0', '0', 'monitor:logininfor:export',  '#', 'admin', sysdate(), '', null, '');
insert into sys_menu values('1045', '账户解锁', '501', '4', '#', '', '', '', 1, 0, 'F', '0', '0', 'monitor:logininfor:unlock',  '#', 'admin', sysdate(), '', null, '');
-- 在线用户按钮
insert into sys_menu values('1046', '在线查询', '109', '1', '#', '', '', '', 1, 0, 'F', '0', '0', 'monitor:online:query',       '#', 'admin', sysdate(), '', null, '');
insert into sys_menu values('1048', '单条强退', '109', '3', '#', '', '', '', 1, 0, 'F', '0', '0', 'monitor:online:forceLogout', '#', 'admin', sysdate(), '', null, '');
-- 数据清理按钮
insert into sys_menu values('2020', '立即清理', '2019', '1', '#', '', '', '', 1, 0, 'F', '0', '0', 'monitor:cleanup:run',  '#', 'admin', sysdate(), '', null, '');
insert into sys_menu values('2021', '策略修改', '2019', '2', '#', '', '', '', 1, 0, 'F', '0', '0', 'monitor:cleanup:edit', '#', 'admin', sysdate(), '', null, '');
-- 访问限流按钮
insert into sys_menu values('2024', '限流配置修改', '2023', '1', '#', '', '', '', 1, 0, 'F', '0', '0', 'monitor:ratelimit:edit', '#', 'admin', sysdate(), '', null, '');
insert into sys_menu values('2025', '封禁手动解禁', '2023', '2', '#', '', '', '', 1, 0, 'F', '0', '0', 'monitor:ratelimit:unban', '#', 'admin', sysdate(), '', null, '');
insert into sys_menu values('2027', '限流日志清空', '2023', '3', '#', '', '', '', 1, 0, 'F', '0', '0', 'monitor:ratelimit:remove', '#', 'admin', sysdate(), '', null, '');
-- 文件管理按钮
insert into sys_menu values('2001', '文件查询', '2000', '1', '#', '', '', '', 1, 0, 'F', '0', '0', 'system:file:query',          '#', 'admin', sysdate(), '', null, '');
insert into sys_menu values('2002', '文件上传', '2000', '2', '#', '', '', '', 1, 0, 'F', '0', '0', 'system:file:upload',         '#', 'admin', sysdate(), '', null, '');
insert into sys_menu values('2003', '文件下载', '2000', '3', '#', '', '', '', 1, 0, 'F', '0', '0', 'system:file:download',       '#', 'admin', sysdate(), '', null, '');
insert into sys_menu values('2004', '文件删除', '2000', '4', '#', '', '', '', 1, 0, 'F', '0', '0', 'system:file:remove',         '#', 'admin', sysdate(), '', null, '');
-- 存储配置按钮
insert into sys_menu values('2006', '存储查询', '2005', '1', '#', '', '', '', 1, 0, 'F', '0', '0', 'system:oss:query',           '#', 'admin', sysdate(), '', null, '');
insert into sys_menu values('2007', '存储新增', '2005', '2', '#', '', '', '', 1, 0, 'F', '0', '0', 'system:oss:add',             '#', 'admin', sysdate(), '', null, '');
insert into sys_menu values('2008', '存储修改', '2005', '3', '#', '', '', '', 1, 0, 'F', '0', '0', 'system:oss:edit',            '#', 'admin', sysdate(), '', null, '');
insert into sys_menu values('2009', '存储删除', '2005', '4', '#', '', '', '', 1, 0, 'F', '0', '0', 'system:oss:remove',          '#', 'admin', sysdate(), '', null, '');


-- ----------------------------
-- 4、用户和角色关联表  用户N-1角色
-- ----------------------------
drop table if exists sys_user_role;
create table sys_user_role (
  user_id   bigint(20) not null comment '用户ID',
  role_id   bigint(20) not null comment '角色ID',
  primary key(user_id, role_id)
) engine=innodb comment = '用户和角色关联表';

-- ----------------------------
-- 初始化-用户和角色关联表数据
-- ----------------------------
insert into sys_user_role values ('1', '1');


-- ----------------------------
-- 5、角色和菜单关联表  角色1-N菜单
-- ----------------------------
drop table if exists sys_role_menu;
create table sys_role_menu (
  role_id   bigint(20) not null comment '角色ID',
  menu_id   bigint(20) not null comment '菜单ID',
  primary key(role_id, menu_id)
) engine=innodb comment = '角色和菜单关联表';

-- ----------------------------
-- 初始化-角色和菜单关联表数据
-- 超级管理员(role_id=1)在代码中默认拥有全部菜单，此处显式授权新增菜单；
-- 普通角色(role_id=2)按轻量版菜单全集授权
-- ----------------------------
insert into sys_role_menu values ('2', '1');
insert into sys_role_menu values ('2', '2');
insert into sys_role_menu values ('2', '4');
insert into sys_role_menu values ('2', '100');
insert into sys_role_menu values ('2', '101');
insert into sys_role_menu values ('2', '102');
insert into sys_role_menu values ('2', '105');
insert into sys_role_menu values ('2', '106');
insert into sys_role_menu values ('2', '108');
insert into sys_role_menu values ('2', '109');
insert into sys_role_menu values ('2', '113');
insert into sys_role_menu values ('2', '114');
insert into sys_role_menu values ('2', '500');
insert into sys_role_menu values ('2', '501');
insert into sys_role_menu values ('2', '1000');
insert into sys_role_menu values ('2', '1001');
insert into sys_role_menu values ('2', '1002');
insert into sys_role_menu values ('2', '1003');
insert into sys_role_menu values ('2', '1004');
insert into sys_role_menu values ('2', '1005');
insert into sys_role_menu values ('2', '1006');
insert into sys_role_menu values ('2', '1007');
insert into sys_role_menu values ('2', '1008');
insert into sys_role_menu values ('2', '1009');
insert into sys_role_menu values ('2', '1010');
insert into sys_role_menu values ('2', '1011');
insert into sys_role_menu values ('2', '1012');
insert into sys_role_menu values ('2', '1013');
insert into sys_role_menu values ('2', '1014');
insert into sys_role_menu values ('2', '1015');
insert into sys_role_menu values ('2', '1025');
insert into sys_role_menu values ('2', '1026');
insert into sys_role_menu values ('2', '1027');
insert into sys_role_menu values ('2', '1028');
insert into sys_role_menu values ('2', '1029');
insert into sys_role_menu values ('2', '1030');
insert into sys_role_menu values ('2', '1031');
insert into sys_role_menu values ('2', '1032');
insert into sys_role_menu values ('2', '1033');
insert into sys_role_menu values ('2', '1034');
insert into sys_role_menu values ('2', '1039');
insert into sys_role_menu values ('2', '1040');
insert into sys_role_menu values ('2', '1041');
insert into sys_role_menu values ('2', '1042');
insert into sys_role_menu values ('2', '1043');
insert into sys_role_menu values ('2', '1044');
insert into sys_role_menu values ('2', '1045');
insert into sys_role_menu values ('2', '1046');
insert into sys_role_menu values ('2', '1048');
-- 文件管理/存储配置 菜单授权（管理员角色 + 普通角色）
insert into sys_role_menu values ('1', '2000');
insert into sys_role_menu values ('1', '2001');
insert into sys_role_menu values ('1', '2002');
insert into sys_role_menu values ('1', '2003');
insert into sys_role_menu values ('1', '2004');
insert into sys_role_menu values ('1', '2005');
insert into sys_role_menu values ('1', '2006');
insert into sys_role_menu values ('1', '2007');
insert into sys_role_menu values ('1', '2008');
insert into sys_role_menu values ('1', '2009');
insert into sys_role_menu values ('2', '2000');
insert into sys_role_menu values ('2', '2001');
insert into sys_role_menu values ('2', '2002');
insert into sys_role_menu values ('2', '2003');
insert into sys_role_menu values ('2', '2004');
insert into sys_role_menu values ('2', '2005');
insert into sys_role_menu values ('2', '2006');
insert into sys_role_menu values ('2', '2007');
insert into sys_role_menu values ('2', '2008');
insert into sys_role_menu values ('2', '2009');


-- ----------------------------
-- 6、操作日志记录
-- ----------------------------
drop table if exists sys_oper_log;
create table sys_oper_log (
  oper_id           bigint(20)      not null auto_increment    comment '日志主键',
  title             varchar(50)     default ''                 comment '模块标题',
  business_type     int(2)          default 0                  comment '业务类型（0其它 1新增 2修改 3删除）',
  method            varchar(200)    default ''                 comment '方法名称',
  request_method    varchar(10)     default ''                 comment '请求方式',
  operator_type     int(1)          default 0                  comment '操作类别（0其它 1后台用户 2手机端用户）',
  oper_name         varchar(50)     default ''                 comment '操作人员',
  oper_url          varchar(255)    default ''                 comment '请求URL',
  oper_ip           varchar(128)    default ''                 comment '主机地址',
  oper_location     varchar(255)    default ''                 comment '操作地点',
  oper_param        varchar(2000)   default ''                 comment '请求参数',
  json_result       varchar(2000)   default ''                 comment '返回参数',
  status            int(1)          default 0                  comment '操作状态（0正常 1异常）',
  error_msg         varchar(2000)   default ''                 comment '错误消息',
  oper_time         datetime                                   comment '操作时间',
  cost_time         bigint(20)      default 0                  comment '消耗时间',
  primary key (oper_id),
  key idx_sys_oper_log_bt (business_type),
  key idx_sys_oper_log_s  (status),
  key idx_sys_oper_log_ot (oper_time)
) engine=innodb auto_increment=100 comment = '操作日志记录';


-- ----------------------------
-- 7、字典类型表
-- ----------------------------
drop table if exists sys_dict_type;
create table sys_dict_type
(
  dict_id          bigint(20)      not null auto_increment    comment '字典主键',
  dict_name        varchar(100)    default ''                 comment '字典名称',
  dict_type        varchar(100)    default ''                 comment '字典类型',
  status           char(1)         default '0'                comment '状态（0正常 1停用）',
  create_by        varchar(64)     default ''                 comment '创建者',
  create_time      datetime                                   comment '创建时间',
  update_by        varchar(64)     default ''                 comment '更新者',
  update_time      datetime                                   comment '更新时间',
  remark           varchar(500)    default null               comment '备注',
  primary key (dict_id),
  unique (dict_type)
) engine=innodb auto_increment=100 comment = '字典类型表';

insert into sys_dict_type values(1,  '用户性别', 'sys_user_sex',        '0', 'admin', sysdate(), '', null, '用户性别列表');
insert into sys_dict_type values(2,  '菜单状态', 'sys_show_hide',       '0', 'admin', sysdate(), '', null, '菜单状态列表');
insert into sys_dict_type values(3,  '系统开关', 'sys_normal_disable',  '0', 'admin', sysdate(), '', null, '系统开关列表');
insert into sys_dict_type values(6,  '系统是否', 'sys_yes_no',          '0', 'admin', sysdate(), '', null, '系统是否列表');
insert into sys_dict_type values(9,  '操作类型', 'sys_oper_type',       '0', 'admin', sysdate(), '', null, '操作类型列表');
insert into sys_dict_type values(10, '系统状态', 'sys_common_status',   '0', 'admin', sysdate(), '', null, '登录状态列表');
insert into sys_dict_type values(11, '公告类型', 'sys_notice_type',   '0', 'admin', sysdate(), '', null, '通知公告类型列表');
insert into sys_dict_type values(12, '公告状态', 'sys_notice_status', '0', 'admin', sysdate(), '', null, '通知公告状态列表');


-- ----------------------------
-- 8、字典数据表
-- ----------------------------
drop table if exists sys_dict_data;
create table sys_dict_data
(
  dict_code        bigint(20)      not null auto_increment    comment '字典编码',
  dict_sort        int(4)          default 0                  comment '字典排序',
  dict_label       varchar(100)    default ''                 comment '字典标签',
  dict_value       varchar(100)    default ''                 comment '字典键值',
  dict_type        varchar(100)    default ''                 comment '字典类型',
  list_class       varchar(100)    default null               comment '表格回显样式',
  is_default       char(1)         default 'N'                comment '是否默认（Y是 N否）',
  status           char(1)         default '0'                comment '状态（0正常 1停用）',
  create_by        varchar(64)     default ''                 comment '创建者',
  create_time      datetime                                   comment '创建时间',
  update_by        varchar(64)     default ''                 comment '更新者',
  update_time      datetime                                   comment '更新时间',
  remark           varchar(500)    default null               comment '备注',
  primary key (dict_code)
) engine=innodb auto_increment=100 comment = '字典数据表';

insert into sys_dict_data values(1,  1,  '男',       '0',       'sys_user_sex',        '',        'Y', '0', 'admin', sysdate(), '', null, '性别男');
insert into sys_dict_data values(2,  2,  '女',       '1',       'sys_user_sex',        '',        'N', '0', 'admin', sysdate(), '', null, '性别女');
insert into sys_dict_data values(3,  3,  '未知',     '2',       'sys_user_sex',        '',        'N', '0', 'admin', sysdate(), '', null, '性别未知');
insert into sys_dict_data values(4,  1,  '显示',     '0',       'sys_show_hide',       'primary', 'Y', '0', 'admin', sysdate(), '', null, '显示菜单');
insert into sys_dict_data values(5,  2,  '隐藏',     '1',       'sys_show_hide',       'danger',  'N', '0', 'admin', sysdate(), '', null, '隐藏菜单');
insert into sys_dict_data values(6,  1,  '正常',     '0',       'sys_normal_disable',  'primary', 'Y', '0', 'admin', sysdate(), '', null, '正常状态');
insert into sys_dict_data values(7,  2,  '停用',     '1',       'sys_normal_disable',  'danger',  'N', '0', 'admin', sysdate(), '', null, '停用状态');
insert into sys_dict_data values(12, 1,  '是',       'Y',       'sys_yes_no',          'primary', 'Y', '0', 'admin', sysdate(), '', null, '系统默认是');
insert into sys_dict_data values(13, 2,  '否',       'N',       'sys_yes_no',          'danger',  'N', '0', 'admin', sysdate(), '', null, '系统默认否');
insert into sys_dict_data values(18, 99, '其他',     '0',       'sys_oper_type',       'info',    'N', '0', 'admin', sysdate(), '', null, '其他操作');
insert into sys_dict_data values(19, 1,  '新增',     '1',       'sys_oper_type',       'info',    'N', '0', 'admin', sysdate(), '', null, '新增操作');
insert into sys_dict_data values(20, 2,  '修改',     '2',       'sys_oper_type',       'info',    'N', '0', 'admin', sysdate(), '', null, '修改操作');
insert into sys_dict_data values(21, 3,  '删除',     '3',       'sys_oper_type',       'danger',  'N', '0', 'admin', sysdate(), '', null, '删除操作');
insert into sys_dict_data values(22, 4,  '授权',     '4',       'sys_oper_type',       'primary', 'N', '0', 'admin', sysdate(), '', null, '授权操作');
insert into sys_dict_data values(23, 5,  '导出',     '5',       'sys_oper_type',       'warning', 'N', '0', 'admin', sysdate(), '', null, '导出操作');
insert into sys_dict_data values(24, 6,  '导入',     '6',       'sys_oper_type',       'warning', 'N', '0', 'admin', sysdate(), '', null, '导入操作');
insert into sys_dict_data values(25, 7,  '强退',     '7',       'sys_oper_type',       'danger',  'N', '0', 'admin', sysdate(), '', null, '强退操作');
insert into sys_dict_data values(27, 9,  '清空数据', '9',       'sys_oper_type',       'danger',  'N', '0', 'admin', sysdate(), '', null, '清空操作');
insert into sys_dict_data values(28, 1,  '成功',     '0',       'sys_common_status',   'primary', 'N', '0', 'admin', sysdate(), '', null, '正常状态');
insert into sys_dict_data values(29, 2,  '失败',     '1',       'sys_common_status',   'danger',  'N', '0', 'admin', sysdate(), '', null, '停用状态');
insert into sys_dict_data values(30, 1, '通知', '1', 'sys_notice_type',   'warning', 'Y', '0', 'admin', sysdate(), '', null, '通知');
insert into sys_dict_data values(31, 2, '公告', '2', 'sys_notice_type',   'success', 'N', '0', 'admin', sysdate(), '', null, '公告');
insert into sys_dict_data values(32, 1, '正常', '0', 'sys_notice_status', 'primary', 'Y', '0', 'admin', sysdate(), '', null, '正常状态');
insert into sys_dict_data values(33, 2, '关闭', '1', 'sys_notice_status', 'danger',  'N', '0', 'admin', sysdate(), '', null, '关闭状态');


-- ----------------------------
-- 9、参数配置表
-- ----------------------------
drop table if exists sys_config;
create table sys_config (
  config_id         int(5)          not null auto_increment    comment '参数主键',
  config_name       varchar(100)    default ''                 comment '参数名称',
  config_key        varchar(100)    default ''                 comment '参数键名',
  config_value      varchar(500)    default ''                 comment '参数键值',
  config_type       char(1)         default 'N'                comment '系统内置（Y是 N否）',
  create_by         varchar(64)     default ''                 comment '创建者',
  create_time       datetime                                   comment '创建时间',
  update_by         varchar(64)     default ''                 comment '更新者',
  update_time       datetime                                   comment '更新时间',
  remark            varchar(500)    default null               comment '备注',
  primary key (config_id)
) engine=innodb auto_increment=100 comment = '参数配置表';

insert into sys_config values(2, '用户管理-账号初始密码',         'sys.user.initPassword',            '123456',        'Y', 'admin', sysdate(), '', null, '初始化密码 123456' );
insert into sys_config values(4, '账号自助-验证码开关',           'sys.account.captchaEnabled',       'true',          'Y', 'admin', sysdate(), '', null, '是否开启验证码功能（true开启，false关闭）');
insert into sys_config values(5, '账号自助-开放注册开关',         'sys.account.registerEnabled',      'false',         'Y', 'admin', sysdate(), '', null, '是否开放自助注册（true开启，false关闭）；开启后登录页显示注册入口');
insert into sys_config values(9, '站点设置-站点名称',             'sys.site.name',                    '七洛管理系统',  'Y', 'admin', sysdate(), '', null, '侧边栏 Logo 与登录页展示的站点名称');
insert into sys_config values(10, '站点设置-浏览器标题',          'sys.site.title',                   '七洛管理系统',  'Y', 'admin', sysdate(), '', null, '浏览器标签页标题（登录页与后台通用）');
insert into sys_config values(6, '用户登录-黑名单列表',           'sys.login.blackIPList',            '',              'Y', 'admin', sysdate(), '', null, '设置登录IP黑名单限制，多个匹配项以;分隔，支持匹配（*通配、网段）');
insert into sys_config values(7, '用户管理-初始密码修改策略',     'sys.account.initPasswordModify',   '1',             'Y', 'admin', sysdate(), '', null, '0：初始密码修改策略关闭，没有任何提示，1：提醒用户，如果未修改初始密码，则在登录时就会提醒修改密码对话框');
insert into sys_config values(8, '用户管理-账号密码更新周期',     'sys.account.passwordValidateDays', '0',             'Y', 'admin', sysdate(), '', null, '密码更新周期（填写数字，数据初始化值为0不限制，若修改必须为大于0小于365的正整数），如果超过这个周期登录系统时，则在登录时就会提醒修改密码对话框');
insert into sys_config values(11, '数据清理-操作日志保留天数',   'sys.cleanup.operLog',       '90',  'Y', 'admin', sysdate(), '', null, 'sys_oper_log 按保留天数自动清理，0 为停用（数据清理页可改）');
insert into sys_config values(12, '数据清理-登录日志保留天数',   'sys.cleanup.logininfor',    '90',  'Y', 'admin', sysdate(), '', null, 'sys_logininfor 按保留天数自动清理，0 为停用（数据清理页可改）');
insert into sys_config values(14, '分层限流总开关',                   'sys.ratelimit.enabled',           'true', 'Y', 'admin', sysdate(), '', null, '关闭后分层限流整体停用（黑白名单一并失效；接口上的注解式 @RateLimiter 不受影响）');
insert into sys_config values(15, '分层限流-角色默认每分钟请求数',     'sys.ratelimit.defaultRpm',        '120',  'Y', 'admin', sysdate(), '', null, '未单独配置的角色按此 RPM 限流，0 为不限流');
insert into sys_config values(16, '分层限流-单IP每分钟请求数',         'sys.ratelimit.ipRpm',             '300',  'Y', 'admin', sysdate(), '', null, 'IP 维度上限（含匿名请求），0 为不限流');
insert into sys_config values(17, '分层限流-验证码线（RPM百分比）',    'sys.ratelimit.captchaRatio',      '80',   'Y', 'admin', sysdate(), '', null, '达到该角色/IP RPM 的百分比触发滑块验证码（429）');
insert into sys_config values(18, '分层限流-封禁线（RPM百分比）',      'sys.ratelimit.banRatio',          '120',  'Y', 'admin', sysdate(), '', null, '达到该角色/IP RPM 的百分比临时封禁 IP 与用户（423），必须大于验证码线');
insert into sys_config values(19, '分层限流-临时封禁时长（分钟）',     'sys.ratelimit.banMinutes',        '10',   'Y', 'admin', sysdate(), '', null, '触发封禁后自动恢复的等待时间，也可在限流页手动解禁');
insert into sys_config values(20, '分层限流-验证码信任期（分钟）',     'sys.ratelimit.captchaPassMinutes', '10',  'Y', 'admin', sysdate(), '', null, '滑块验证通过后的信任期，期内不再弹验证码（计数与封禁线照常）');
insert into sys_config values(21, '分层限流-角色[admin]每分钟请求数',  'sys.ratelimit.role.admin',        '600',  'Y', 'admin', sysdate(), '', null, '超管角色示例：超管(userId=1)用户维度默认不限流，此键供页面展示与策略参考');
insert into sys_config values(22, '分层限流-IP白名单',                'sys.ratelimit.ipWhitelist',        '',    'Y', 'admin', sysdate(), '', null, '受信地址跳过所有限流；分号分隔、支持 * 通配（如 192.168.1.*;10.0.0.5），限流页可改');
insert into sys_config values(23, '分层限流-IP黑名单',                'sys.ratelimit.ipBlacklist',        '',    'Y', 'admin', sysdate(), '', null, '拒绝地址直接 423；分号分隔、支持 * 通配（如 203.0.113.7），仅作用于 API 请求（登录专用黑名单 sys.login.blackIPList 不受影响），限流页可改');
insert into sys_config values(24, '数据清理-限流日志保留天数',        'sys.cleanup.rateLimitLog',         '30',  'Y', 'admin', sysdate(), '', null, 'sys_rate_limit_log 按保留天数自动清理，0 为停用（数据清理页可改）');
insert into sys_config values(29, '账号自助-验证码类型',              'sys.account.captchaTypes',         'SLIDER', 'Y', 'admin', sysdate(), '', null, '验证码类型：SLIDER滑块、ROTATE旋转、CONCAT滑动还原、WORD_IMAGE_CLICK文字点选；单值固定，逗号分隔则每次生成随机混用，缺省或值非法时回落滑块（改后即热生效）');


-- ----------------------------
-- 10、系统访问记录
-- ----------------------------
drop table if exists sys_logininfor;
create table sys_logininfor (
  info_id        bigint(20)     not null auto_increment   comment '访问ID',
  user_name      varchar(50)    default ''                comment '用户账号',
  ipaddr         varchar(128)   default ''                comment '登录IP地址',
  login_location varchar(255)   default ''                comment '登录地点',
  browser        varchar(50)    default ''                comment '浏览器类型',
  os             varchar(50)    default ''                comment '操作系统',
  status         char(1)        default '0'               comment '登录状态（0成功 1失败）',
  msg            varchar(255)   default ''                comment '提示消息',
  login_time     datetime                                 comment '访问时间',
  primary key (info_id),
  key idx_sys_logininfor_s  (status),
  key idx_sys_logininfor_lt (login_time)
) engine=innodb auto_increment=100 comment = '系统访问记录';


-- ----------------------------
-- 11、对象存储配置表（新增）
-- ----------------------------
drop table if exists sys_oss_config;
create table sys_oss_config (
  oss_config_id     bigint(20)      not null auto_increment    comment '配置ID',
  config_key        varchar(20)     default ''                 comment '配置键（aliyun/tencent/minio/local）',
  access_key        varchar(255)    default ''                 comment '访问密钥',
  secret_key        varchar(255)    default ''                 comment '秘密密钥',
  endpoint          varchar(255)    default ''                 comment '对象存储端点',
  bucket_name       varchar(255)    default ''                 comment '存储桶名称',
  is_https          char(1)         default 'N'                comment '是否HTTPS（Y是 N否）',
  status            char(1)         default '1'                comment '状态（0默认存储 1停用）',
  create_by         varchar(64)     default ''                 comment '创建者',
  create_time       datetime                                   comment '创建时间',
  update_by         varchar(64)     default ''                 comment '更新者',
  update_time       datetime                                   comment '更新时间',
  remark            varchar(500)    default null               comment '备注',
  primary key (oss_config_id)
) engine=innodb auto_increment=5 comment = '对象存储配置表';

-- ----------------------------
-- 初始化-对象存储配置表数据（密钥留空待填，local 为默认存储）
-- ----------------------------
insert into sys_oss_config values(1, 'aliyun',  '', '', 'https://oss-cn-hangzhou.aliyuncs.com',  'qiluo', 'Y', '1', 'admin', sysdate(), '', null, '阿里云对象存储（密钥待填）');
insert into sys_oss_config values(2, 'tencent', '', '', 'https://cos.ap-guangzhou.myqcloud.com', 'qiluo', 'Y', '1', 'admin', sysdate(), '', null, '腾讯云对象存储（密钥待填）');
insert into sys_oss_config values(3, 'minio',   '', '', 'http://127.0.0.1:9000',                 'qiluo', 'N', '1', 'admin', sysdate(), '', null, 'MinIO 对象存储（密钥待填）');
insert into sys_oss_config values(4, 'local',   '', '', '',                                      '',      'N', '0', 'admin', sysdate(), '', null, '本地存储（默认）');


-- ----------------------------
-- 12、文件信息表（新增）
-- ----------------------------
drop table if exists sys_file;
create table sys_file (
  file_id           bigint(20)      not null auto_increment    comment '文件ID',
  file_name         varchar(100)    default ''                 comment '存储对象名（生成名）',
  original_name     varchar(100)    default ''                 comment '原始文件名',
  file_key          varchar(500)    default ''                 comment '对象存储相对key',
  file_type         varchar(20)     default ''                 comment '存储类型（对应sys_oss_config.config_key）',
  mime_type         varchar(100)    default ''                 comment 'MIME类型',
  file_size         bigint(20)      default 0                  comment '文件大小（字节）',
  remark            varchar(500)    default null               comment '备注',
  create_by         varchar(64)     default ''                 comment '创建者',
  create_time       datetime                                   comment '创建时间',
  update_by         varchar(64)     default ''                 comment '更新者',
  update_time       datetime                                   comment '更新时间',
  primary key (file_id),
  key idx_file_type (file_type)
) engine=innodb auto_increment=100 comment = '文件信息表';


-- ----------------------------
-- 13、通知公告表（公告内容为 Markdown 文本）
-- ----------------------------
drop table if exists sys_notice;
create table sys_notice (
  notice_id      bigint(20)      not null auto_increment    comment '公告ID',
  notice_title   varchar(100)    not null                   comment '公告标题',
  notice_type    char(1)         not null                   comment '公告类型（1通知 2公告）',
  notice_content longtext        default null               comment '公告内容（Markdown）',
  status         char(1)         default '0'                comment '公告状态（0正常 1关闭）',
  create_by      varchar(64)     default ''                 comment '创建者',
  create_time    datetime                                   comment '创建时间',
  update_by      varchar(64)     default ''                 comment '更新者',
  update_time    datetime                                   comment '更新时间',
  remark         varchar(255)    default null               comment '备注',
  primary key (notice_id)
) engine=innodb auto_increment=100 comment = '通知公告表';

-- ----------------------------
-- 14、公告已读记录表
-- ----------------------------
drop table if exists sys_notice_read;
create table sys_notice_read (
  read_id        bigint(20)      not null auto_increment    comment '已读记录ID',
  notice_id      bigint(20)      not null                   comment '公告ID',
  user_id        bigint(20)      not null                   comment '用户ID',
  read_time      datetime                                   comment '已读时间',
  primary key (read_id),
  unique key uk_notice_user (notice_id, user_id)
) engine=innodb auto_increment=100 comment = '公告已读记录表';

-- ----------------------------
-- 初始化-种子公告（首页/公告列表演示数据）
-- ----------------------------
insert into sys_notice values(1, '欢迎使用七洛管理系统', '2', '欢迎使用**七洛管理系统**！\n\n本系统是一个轻量级管理系统框架，内置：\n\n- 基于角色的权限控制（RBAC）与动态菜单路由\n- 通知公告（支持已读跟踪）\n- 文件上传与多对象存储\n\n使用建议：请在右上角「系统设置」中挑选喜欢的主题配色。', '0', 'admin', sysdate(), '', null, '种子公告');
insert into sys_notice values(2, '系统上线通知', '1', '七洛管理系统已完成部署上线。\n\n各业务系统接入或二次开发前，请先阅读项目 `AGENTS.md` 与 `wiki.md` 中的模块边界与开发约定。', '0', 'admin', sysdate(), '', null, '种子公告');


-- ----------------------------
-- 15、限流日志表（验证码挑战/临时封禁/黑名单拒绝事件）
-- ----------------------------
drop table if exists sys_rate_limit_log;
create table sys_rate_limit_log (
  log_id      bigint(20)      not null auto_increment    comment '日志ID',
  type        char(1)         not null default '1'       comment '事件类型（1验证码挑战 2临时封禁 3黑名单拒绝）',
  user_name   varchar(50)     default ''                 comment '触发用户（匿名空）',
  ipaddr      varchar(128)    default ''                 comment '触发IP',
  uri         varchar(255)    default ''                 comment '请求URI',
  msg         varchar(255)    default ''                 comment '事件描述',
  log_time    datetime                                   comment '事件时间',
  primary key (log_id),
  key idx_rate_limit_log_type (type),
  key idx_rate_limit_log_lt (log_time)
) engine=innodb auto_increment=100 comment = '限流日志表';

-- ----------------------------
-- 16、AI 游戏子系统表（18 张；直接建成 upgrade_ai_game → upgrade_adventure → upgrade_lobby → upgrade_friends 之后的最终结构）
-- 说明：game_ai_job 已含 kind/request_key，seat 可空，并含 uk_job_request；game_player 角色、游戏菜单与配置见第 17 节。
-- ----------------------------
drop table if exists game_model_config;
create table game_model_config (
  id             bigint(20)      not null auto_increment    comment '模型配置主键',
  payload        longtext        not null                   comment '不含凭证的配置JSON',
  credential     text                                       comment '专用环境变量名或AES-GCM密文',
  version        bigint(20)      not null default 0         comment '配置版本',
  create_time    datetime        not null                   comment '创建时间',
  update_time    datetime        not null                   comment '更新时间',
  primary key (id)
) engine=innodb default charset=utf8mb4 comment = '游戏模型配置';

drop table if exists game_agent;
create table game_agent (
  id             bigint(20)      not null auto_increment    comment '智能体主键',
  user_id        bigint(20)      not null                   comment '所属用户',
  payload        longtext        not null                   comment '智能体偏好JSON',
  create_time    datetime        not null                   comment '创建时间',
  update_time    datetime        not null                   comment '更新时间',
  primary key (id),
  key idx_agent_user (user_id)
) engine=innodb default charset=utf8mb4 comment = '个人游戏智能体';

drop table if exists game_match;
create table game_match (
  id             varchar(36)     not null                   comment '对局UUID',
  user_id        bigint(20)      not null                   comment '对局拥有者',
  command_id     varchar(64)     not null                   comment '开局幂等命令',
  game_type      varchar(20)     not null                   comment '游戏类型',
  status         varchar(20)     not null                   comment '对局状态',
  version        bigint(20)      not null default 0         comment 'CAS局面版本',
  payload        longtext        not null                   comment '完整局面和席位配置快照',
  create_time    datetime        not null                   comment '创建时间',
  update_time    datetime        not null                   comment '更新时间',
  primary key (id),
  unique key uk_match_command (user_id, command_id),
  key idx_match_user (user_id, status, update_time),
  key idx_match_cleanup (status, update_time)
) engine=innodb default charset=utf8mb4 comment = '游戏对局';

drop table if exists game_move;
create table game_move (
  id             bigint(20)      not null auto_increment    comment '动作主键',
  match_id       varchar(36)     not null                   comment '所属对局',
  seq            bigint(20)      not null                   comment '局内序号',
  command_id     varchar(64)     not null                   comment '动作幂等命令',
  payload        longtext        not null                   comment '动作和回放快照JSON',
  create_time    datetime        not null                   comment '动作时间',
  primary key (id),
  unique key uk_move_seq (match_id, seq),
  unique key uk_move_command (match_id, command_id)
) engine=innodb default charset=utf8mb4 comment = '游戏动作事件';

drop table if exists game_ai_job;
create table game_ai_job (
  id             varchar(36)     not null                   comment '任务UUID',
  match_id       varchar(36)     not null                   comment '所属对局',
  user_id        bigint(20)      not null                   comment '所属用户',
  version        bigint(20)      not null                   comment '请求时局面版本',
  seat           int(11)         default null               comment '棋类AI席位；叙事任务为空',
  kind           varchar(16)     not null default 'DECISION' comment '任务用途',
  request_key    varchar(96)     not null                   comment '用途内稳定请求键',
  phase          varchar(20)     not null                   comment '任务阶段',
  payload        longtext        not null                   comment '任务参数和公开反馈',
  lease_until    datetime        not null                   comment '任务租约到期',
  create_time    datetime        not null                   comment '创建时间',
  update_time    datetime        not null                   comment '更新时间',
  primary key (id),
  unique key uk_job_turn (match_id, version, seat),
  unique key uk_job_request (match_id, kind, request_key),
  key idx_job_user (user_id, phase),
  key idx_job_lease (phase, lease_until)
) engine=innodb default charset=utf8mb4 comment = '游戏AI任务';

drop table if exists game_ai_call;
create table game_ai_call (
  id             bigint(20)      not null auto_increment    comment '调用主键',
  user_id        bigint(20)      not null                   comment '调用用户',
  match_id       varchar(36)     default null               comment '关联对局，测试为空',
  payload        longtext        not null                   comment '脱敏计量和调用结果',
  create_time    datetime        not null                   comment '调用时间',
  primary key (id),
  key idx_call_user (user_id, create_time),
  key idx_call_cleanup (create_time)
) engine=innodb default charset=utf8mb4 comment = '游戏模型调用记录';

drop table if exists game_ai_usage_daily;
create table game_ai_usage_daily (
  user_id        bigint(20)      not null                   comment '额度用户',
  usage_date     date            not null                   comment '计量日期',
  calls          bigint(20)      not null default 0         comment '已用及预留调用次数',
  tokens         bigint(20)      not null default 0         comment '已用及预留Token',
  primary key (user_id, usage_date)
) engine=innodb default charset=utf8mb4 comment = '游戏每日额度账本';

drop table if exists game_adventure_content;
create table game_adventure_content (
  id             bigint(20)      not null auto_increment    comment '正文主键',
  match_id       varchar(36)     not null                   comment '冒险对局UUID',
  seq            bigint(20)      not null                   comment '提交后的对局序号',
  payload        longtext        not null                   comment '已审核正文与生成来源JSON',
  create_time    datetime        not null                   comment '创建时间',
  primary key (id),
  unique key uk_adventure_content_seq (match_id, seq),
  key idx_adventure_content_time (create_time)
) engine=innodb default charset=utf8mb4 comment = '冒险正文分块';

drop table if exists game_room;
create table game_room (
  id             varchar(36)     not null                   comment '房间UUID',
  code           char(6)         not null                   comment '6位房间号，前导0保留，作邀请凭证',
  game_type      varchar(20)     not null                   comment '游戏类型',
  variant        varchar(16)     not null default ''        comment '游戏变体',
  players        int(11)         not null                   comment '开局桌面人数，含AI补位',
  visibility     varchar(8)      not null                   comment 'PUBLIC公开 / PRIVATE私有',
  status         varchar(16)     not null                   comment 'WAITING等待 / COUNTDOWN自动开局倒计时 / PLAYING对局中',
  host_user_id   bigint(20)      not null                   comment '房主用户',
  ai_fill        tinyint(4)      not null default 0         comment '空位是否由AI补位',
  auto_start_at  datetime        default null               comment '匹配房自动开局时刻，非倒计时为空',
  match_id       varchar(36)     default null               comment '开局后的对局UUID',
  create_time    datetime        not null                   comment '创建时间',
  update_time    datetime        not null                   comment '更新时间',
  primary key (id),
  unique key uk_room_code (code),
  key idx_room_list (visibility, status, game_type, create_time),
  key idx_room_match (match_id)
) engine=innodb default charset=utf8mb4 comment = '联机房间';

drop table if exists game_room_member;
create table game_room_member (
  id             bigint(20)      not null auto_increment    comment '成员主键',
  room_id        varchar(36)     not null                   comment '所属房间',
  user_id        bigint(20)      not null                   comment '成员用户',
  seat_no        int(11)         not null                   comment '房间内座位号，从1开始',
  ready          tinyint(4)      not null default 0         comment '是否已准备进入下一局，房主恒为1',
  hidden         tinyint(4)      not null default 0         comment '最近一次心跳是否页面隐藏',
  joined_at      datetime        not null                   comment '加入时间',
  last_seen      datetime        not null                   comment '最近心跳时间，判定在场',
  primary key (id),
  unique key uk_room_member_user (user_id),
  unique key uk_room_member_seat (room_id, seat_no)
) engine=innodb default charset=utf8mb4 comment = '联机房间成员';

drop table if exists game_match_queue;
create table game_match_queue (
  user_id        bigint(20)      not null                   comment '排队用户，一人一队',
  game_type      varchar(20)     not null                   comment '游戏类型',
  variant        varchar(16)     not null default ''        comment '游戏变体',
  players        int(11)         not null                   comment '目标桌面人数',
  rating         int(11)         not null                   comment '入队时的天梯积分快照',
  hidden         tinyint(4)      not null default 0         comment '最近一次心跳是否页面隐藏',
  enqueued_at    datetime        not null                   comment '入队时间，作为配对锚点',
  last_seen      datetime        not null                   comment '最近心跳时间，超时出队',
  primary key (user_id),
  key idx_queue_pool (game_type, variant, players, enqueued_at)
) engine=innodb default charset=utf8mb4 comment = '联机匹配队列';

drop table if exists game_match_player;
create table game_match_player (
  id             bigint(20)      not null auto_increment    comment '参与者主键',
  match_id       varchar(36)     not null                   comment '所属对局',
  user_id        bigint(20)      not null                   comment '真人参与者',
  seat           int(11)         not null                   comment '对局席位号',
  outcome        varchar(16)     default null               comment 'WIN/LOSS/DRAW/UNFINISHED，进行中为空',
  end_reason     varchar(24)     default null               comment '结束原因码',
  rated          tinyint(4)      not null default 0         comment '本局是否计入天梯',
  rating_delta   int(11)         default null               comment '本局积分变化，未结算为空',
  left_early     tinyint(4)      not null default 0         comment '是否中途离场',
  create_time    datetime        not null                   comment '加入对局时间',
  primary key (id),
  unique key uk_match_player_user (match_id, user_id),
  unique key uk_match_player_seat (match_id, seat),
  key idx_match_player_user (user_id)
) engine=innodb default charset=utf8mb4 comment = '对局真人参与者';

drop table if exists game_player_stats;
create table game_player_stats (
  game_type      varchar(20)     not null                   comment '游戏类型',
  user_id        bigint(20)      not null                   comment '用户',
  rating         int(11)         not null default 1200      comment '天梯积分',
  peak_rating    int(11)         not null default 1200      comment '历史最高积分',
  rated_played   int(11)         not null default 0         comment '计分场次',
  rated_wins     int(11)         not null default 0         comment '计分胜场',
  rated_losses   int(11)         not null default 0         comment '计分负场',
  rated_draws    int(11)         not null default 0         comment '计分平局',
  streak         int(11)         not null default 0         comment '当前连胜，负数表示连败',
  best_streak    int(11)         not null default 0         comment '历史最佳连胜',
  ai_played      int(11)         not null default 0         comment '人机正常结束场次',
  ai_wins        int(11)         not null default 0         comment '人机胜场',
  ai_losses      int(11)         not null default 0         comment '人机负场',
  ai_draws       int(11)         not null default 0         comment '人机平局',
  ai_unfinished  int(11)         not null default 0         comment '人机未完成场次，主动放弃与超时未完成合计',
  update_time    datetime        not null                   comment '更新时间',
  primary key (game_type, user_id),
  key idx_stats_rating (game_type, rating),
  key idx_stats_ai_wins (game_type, ai_wins),
  key idx_stats_user (user_id)
) engine=innodb default charset=utf8mb4 comment = '游戏玩家统计';

drop table if exists game_rating_log;
create table game_rating_log (
  id             bigint(20)      not null auto_increment    comment '流水主键',
  match_id       varchar(36)     not null                   comment '所属对局',
  user_id        bigint(20)      not null                   comment '流水用户',
  game_type      varchar(20)     not null                   comment '游戏类型',
  scored         tinyint(4)      not null default 0         comment '本行是否计分',
  unscored_reason varchar(32)    default null               comment '不计分原因码',
  side           varchar(16)     not null default ''        comment '阵营键，斗地主为LANDLORD/FARMER，其余每人自成阵营',
  outcome        varchar(16)     default null               comment 'WIN/LOSS/DRAW/UNFINISHED',
  end_reason     varchar(24)     default null               comment '结束原因码',
  rating_before  int(11)         not null                   comment '结算前积分',
  delta          int(11)         not null default 0         comment '积分变化',
  rating_after   int(11)         not null                   comment '结算后积分',
  left_early     tinyint(4)      not null default 0         comment '是否中途离场',
  rule           varchar(32)     not null                   comment '积分规则版本，如elo-pair-k32-v1',
  pair_detail    text            default null               comment '成对计算明细JSON，仅供内部复算',
  create_time    datetime        not null                   comment '结算时间',
  primary key (id),
  unique key uk_rating_log_match_user (match_id, user_id),
  key idx_rating_log_user (user_id, game_type, create_time)
) engine=innodb default charset=utf8mb4 comment = '天梯积分流水';

drop table if exists game_rating_pair_daily;
create table game_rating_pair_daily (
  game_type      varchar(20)     not null                   comment '游戏类型',
  rating_day     date            not null                   comment 'UTC自然日',
  user_low       bigint(20)      not null                   comment '较小的user_id',
  user_high      bigint(20)      not null                   comment '较大的user_id',
  cnt            int(11)         not null default 0         comment '当日同对局计数，含因上限被跳过的对局',
  primary key (game_type, rating_day, user_low, user_high)
) engine=innodb default charset=utf8mb4 comment = '同一对手每日计分局计数';

drop table if exists game_friend;
create table game_friend (
  user_id        bigint(20)      not null                   comment '好友关系拥有者用户ID',
  friend_id      bigint(20)      not null                   comment '好友用户ID',
  create_time    datetime        not null                   comment '成为好友时间（UTC）',
  primary key (user_id, friend_id),
  key idx_friend_time (user_id, create_time),
  key idx_friend_reverse (friend_id)
) engine=innodb default charset=utf8mb4 comment = '好友关系（双向各存一行，事务内成对写入/删除）';

drop table if exists game_friend_request;
create table game_friend_request (
  from_user_id   bigint(20)      not null                   comment '申请人用户ID',
  to_user_id     bigint(20)      not null                   comment '被申请人用户ID',
  create_time    datetime        not null                   comment '申请时间（UTC）',
  update_time    datetime        not null                   comment '最近更新时间（UTC）',
  primary key (from_user_id, to_user_id),
  key idx_req_to (to_user_id, create_time),
  key idx_req_from (from_user_id, create_time)
) engine=innodb default charset=utf8mb4 comment = '待处理好友申请（同意/拒绝/撤回即删除）';

drop table if exists game_room_invite;
create table game_room_invite (
  id             bigint(20)      not null auto_increment    comment '邀请主键',
  room_id        varchar(36)     not null                   comment '目标房间UUID',
  from_user_id   bigint(20)      not null                   comment '邀请人用户ID',
  to_user_id     bigint(20)      not null                   comment '被邀请人用户ID',
  create_time    datetime        not null                   comment '邀请时间（UTC）',
  update_time    datetime        not null                   comment '最近更新时间（UTC）',
  primary key (id),
  unique key uk_room_invite_target (room_id, to_user_id),
  key idx_invite_to (to_user_id, create_time),
  key idx_invite_from (from_user_id, create_time),
  key idx_invite_pair (from_user_id, to_user_id)
) engine=innodb default charset=utf8mb4 comment = '待处理房间邀请（同意/拒绝/撤回/失效即删除或查询过滤）';

-- ----------------------------
-- 17、AI 游戏子系统初始化数据：角色 / 菜单 / 角色菜单授权 / 配置 / 站点名
-- 说明：等价于 upgrade_ai_game.sql + upgrade_adventure.sql + upgrade_lobby.sql + upgrade_friends.sql 的数据部分；
--       父级菜单一律用内联派生表反查（不写死 menu_id）；game_player 不自动分配给任何用户。
-- ----------------------------
insert into sys_role(role_name, role_key, role_sort, menu_check_strictly, status, del_flag, create_by, create_time, remark)
select '游戏玩家', 'game_player', 3, 1, '0', '0', 'admin', sysdate(), '仅游戏权限，不含模型管理'
where not exists (select 1 from sys_role where role_key = 'game_player');

-- “游戏空间”父菜单（M）
insert into sys_menu(menu_name, parent_id, order_num, path, component, route_name, is_frame, is_cache, menu_type, visible, status, perms, icon, create_by, create_time)
select '游戏空间', 0, 0, 'game', null, 'Game', 1, 1, 'M', '0', '0', '', 'game', 'admin', sysdate()
where not exists (select 1 from sys_menu where parent_id = 0 and path = 'game');

-- 游戏子菜单（C，共 11 个：广场/智能体/历史/详情/对局/冒险工坊/文字冒险/联机大厅/排行榜/房间/好友）
insert into sys_menu(menu_name, parent_id, order_num, path, component, route_name, is_frame, is_cache, menu_type, visible, status, perms, icon, create_by, create_time)
select n.title, p.parent_id, n.sort, n.path, n.component, n.route, 1, 1, 'C', n.hidden, '0', n.perm, n.icon, 'admin', sysdate()
from (
  select '游戏广场' title, 1 sort, 'plaza' path, 'game/plaza/index' component, 'GamePlaza' route, '0' hidden, 'game:plaza:list' perm, 'dashboard' icon
  union all select '我的智能体', 2, 'agents', 'game/agents/index', 'GameAgents', '0', 'game:agent:list', 'peoples'
  union all select '对局记录', 3, 'history', 'game/history/index', 'GameHistory', '0', 'game:match:query', 'log'
  union all select '游戏详情', 4, 'detail/:gameType', 'game/detail/index', 'GameDetail', '1', 'game:match:play', 'game'
  union all select '游戏对局', 5, 'play/:id', 'game/play/index', 'GamePlay', '1', 'game:match:play', 'game'
  union all select '冒险工坊', 6, 'adventure/create', 'game/adventure/index', 'AdventureCreate', '1', 'game:match:play', 'game'
  union all select '文字冒险', 7, 'adventure/play/:id', 'game/adventure/play', 'AdventurePlay', '1', 'game:match:play', 'game'
  union all select '联机大厅', 8, 'lobby', 'game/lobby/index', 'GameLobby', '0', 'game:plaza:list', 'peoples'
  union all select '排行榜', 9, 'leaderboard', 'game/leaderboard/index', 'GameLeaderboard', '0', 'game:plaza:list', 'log'
  union all select '房间', 10, 'room/:id', 'game/room/index', 'GameRoom', '1', 'game:match:play', 'online'
  union all select '好友', 11, 'friends', 'game/friends/index', 'GameFriends', '0', 'game:plaza:list', 'peoples'
) n
cross join (select min(menu_id) parent_id from sys_menu where parent_id = 0 and path = 'game') p
where p.parent_id is not null
  and not exists (select 1 from sys_menu m where m.parent_id = p.parent_id and m.path = n.path);

-- 智能体按钮（F，挂在“游戏空间”下）
insert into sys_menu(menu_name, parent_id, order_num, path, menu_type, visible, status, perms, is_frame, is_cache, create_by, create_time)
select n.title, p.parent_id, 10, '#', 'F', '0', '0', n.perm, 1, 1, 'admin', sysdate()
from (
  select '新增智能体' title, 'game:agent:add' perm
  union all select '修改智能体', 'game:agent:edit'
  union all select '删除智能体', 'game:agent:remove'
) n
cross join (select min(menu_id) parent_id from sys_menu where parent_id = 0 and path = 'game') p
where p.parent_id is not null
  and not exists (select 1 from sys_menu m where m.perms = n.perm);

-- 系统管理 → 游戏模型菜单与按钮
insert into sys_menu(menu_name, parent_id, order_num, path, component, route_name, is_frame, is_cache, menu_type, visible, status, perms, icon, create_by, create_time)
select '游戏模型', p.parent_id, 20, 'gameModel', 'system/gameModel/index', 'GameModel', 1, 1, 'C', '0', '0', 'system:gameModel:list', 'system', 'admin', sysdate()
from (select min(menu_id) parent_id from sys_menu where parent_id = 0 and path = 'system') p
where p.parent_id is not null
  and not exists (select 1 from sys_menu where perms = 'system:gameModel:list');

insert into sys_menu(menu_name, parent_id, order_num, path, menu_type, visible, status, perms, is_frame, is_cache, create_by, create_time)
select n.title, p.parent_id, 1, '#', 'F', '0', '0', n.perm, 1, 1, 'admin', sysdate()
from (
  select '新增模型' title, 'system:gameModel:add' perm
  union all select '修改模型', 'system:gameModel:edit'
  union all select '删除模型', 'system:gameModel:remove'
  union all select '测试模型', 'system:gameModel:test'
) n
cross join (select min(menu_id) parent_id from sys_menu where perms = 'system:gameModel:list') p
where p.parent_id is not null
  and not exists (select 1 from sys_menu m where m.perms = n.perm);

-- 系统监控 → AI调用监控菜单与按钮
insert into sys_menu(menu_name, parent_id, order_num, path, component, route_name, is_frame, is_cache, menu_type, visible, status, perms, icon, create_by, create_time)
select 'AI调用监控', p.parent_id, 20, 'gameAi', 'monitor/gameAi/index', 'GameAiMonitor', 1, 1, 'C', '0', '0', 'monitor:gameAi:list', 'monitor', 'admin', sysdate()
from (select min(menu_id) parent_id from sys_menu where parent_id = 0 and path = 'monitor') p
where p.parent_id is not null
  and not exists (select 1 from sys_menu where perms = 'monitor:gameAi:list');

insert into sys_menu(menu_name, parent_id, order_num, path, menu_type, visible, status, perms, is_frame, is_cache, create_by, create_time)
select '修改额度', p.parent_id, 1, '#', 'F', '0', '0', 'monitor:gameAi:edit', 1, 1, 'admin', sysdate()
from (select min(menu_id) parent_id from sys_menu where perms = 'monitor:gameAi:list') p
where p.parent_id is not null
  and not exists (select 1 from sys_menu where perms = 'monitor:gameAi:edit');

-- 角色-菜单授权：仅 game_player 获得“游戏空间”整棵子树（父菜单 + 11 个 C 子菜单 + 3 个智能体按钮 = 15 行）；
-- 超级管理员(role_id=1)代码内默认拥有全部菜单，普通角色(role_id=2)仅保留原有授权；不向 sys_user_role 写入任何行。
insert into sys_role_menu(role_id, menu_id)
select r.role_id, m.menu_id
from sys_role r, (select min(menu_id) parent_id from sys_menu where parent_id = 0 and path = 'game') p, sys_menu m
where r.role_key = 'game_player'
  and (m.menu_id = p.parent_id or m.parent_id = p.parent_id)
  and not exists (select 1 from sys_role_menu rm where rm.role_id = r.role_id and rm.menu_id = m.menu_id);

-- 12 个游戏相关配置键（3 个来自 upgrade_ai_game，9 个来自 upgrade_lobby；键存在即跳过，不写死 config_id）
insert into sys_config(config_name, config_key, config_value, config_type, create_by, create_time, remark)
select n.title, n.k, n.v, 'Y', 'admin', sysdate(), n.title from (
  select '游戏AI额度' title, 'sys.game.quota' k, '{"dailyCalls":1000,"dailyTokens":1000000,"rpm":30,"concurrency":1}' v
  union all select '游戏对局保留天数', 'sys.cleanup.gameMatch', '90'
  union all select 'AI调用保留天数', 'sys.cleanup.gameAiCall', '30'
  union all select '天梯上榜门槛（计分局数）', 'sys.game.rating.minRatedGames', '5'
  union all select '同一对手每日计分局上限（0=不限）', 'sys.game.rating.sameOpponentDailyCap', '5'
  union all select '匹配队列离线秒数', 'sys.game.queue.offlineSeconds', '90'
  union all select '房间离线秒数', 'sys.game.room.offlineSeconds', '90'
  union all select '多人对局掉线秒数', 'sys.game.match.offlineSeconds', '120'
  union all select '多人回合时限秒数（0=关闭）', 'sys.game.match.turnSeconds', '180'
  union all select '多人局全员离线作废分钟', 'sys.game.match.allOfflineMinutes', '10'
  union all select '多人局无走子过期小时', 'sys.game.match.idleHours', '24'
  union all select '单人局无走子过期天数（0=永不）', 'sys.game.match.soloIdleDays', '14'
) n
where not exists (select 1 from sys_config c where c.config_key = n.k);

-- 站点名更新为“七洛AI游戏”（对应 upgrade_ai_game.sql 末尾的 UPDATE）
update sys_config set config_value = '七洛AI游戏', update_time = sysdate()
 where config_key in ('sys.site.name', 'sys.site.title')
   and config_value in ('七洛管理系统', '七洛管理系统框架');
