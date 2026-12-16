-- 好友系统增量迁移：好友关系、待处理好友申请、待处理房间邀请，以及「好友」菜单与 game_player 授权。
-- 执行顺序：qiluo.sql（仅全新空库）→ upgrade_ai_game.sql → upgrade_adventure.sql → upgrade_lobby.sql → 本文件。
-- 本文件只新增表、菜单与角色授权，不改动任何既有表结构与既有数据；不新增 sys_config 键
--   （好友上限 200、待处理申请与待处理邀请单用户各 100 为 LobbyContracts 与服务层常量，不入库）。
-- 幂等约定：逐条语句独立幂等（CREATE TABLE IF NOT EXISTS / INSERT ... SELECT ... WHERE NOT EXISTS），
--   不使用会话变量、动态 SQL 预处理与客户端语句分隔符，可在任意连接上逐条重复执行；适用 MySQL 5.7/8.0（InnoDB、utf8mb4）。
-- 缺表影响：未执行本脚本时，既有大厅 / 房间 / 匹配 / 排行榜 / 历史 / 会话接口不受影响；
--   只有 /game/friends/** 与房间邀请端点会因缺表报 500（好友新表不被既有表反向依赖）。
-- 部署顺序：停旧后端 → 备份 → 执行本脚本 → 部署含好友功能的后端与前端（新菜单 friends 需前端 game/friends/index 已上线）。
-- 前置备份（在目标库执行，示例）：
--   mysqldump -uroot -p --single-transaction qiluo sys_menu sys_role_menu > backup_friends_before.sql
-- 回滚：见文件末尾注释（按逆序删除授权、菜单与三张表；不影响其他游戏数据）。

CREATE TABLE IF NOT EXISTS game_friend (
 user_id BIGINT NOT NULL COMMENT '好友关系拥有者用户ID',
 friend_id BIGINT NOT NULL COMMENT '好友用户ID',
 create_time DATETIME NOT NULL COMMENT '成为好友时间（UTC）',
 PRIMARY KEY(user_id,friend_id),
 KEY idx_friend_time(user_id,create_time),
 KEY idx_friend_reverse(friend_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='好友关系（双向各存一行，事务内成对写入/删除）';

CREATE TABLE IF NOT EXISTS game_friend_request (
 from_user_id BIGINT NOT NULL COMMENT '申请人用户ID',
 to_user_id BIGINT NOT NULL COMMENT '被申请人用户ID',
 create_time DATETIME NOT NULL COMMENT '申请时间（UTC）',
 update_time DATETIME NOT NULL COMMENT '最近更新时间（UTC）',
 PRIMARY KEY(from_user_id,to_user_id),
 KEY idx_req_to(to_user_id,create_time),
 KEY idx_req_from(from_user_id,create_time)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='待处理好友申请（同意/拒绝/撤回即删除）';

CREATE TABLE IF NOT EXISTS game_room_invite (
 id BIGINT NOT NULL AUTO_INCREMENT COMMENT '邀请主键',
 room_id VARCHAR(36) NOT NULL COMMENT '目标房间UUID',
 from_user_id BIGINT NOT NULL COMMENT '邀请人用户ID',
 to_user_id BIGINT NOT NULL COMMENT '被邀请人用户ID',
 create_time DATETIME NOT NULL COMMENT '邀请时间（UTC）',
 update_time DATETIME NOT NULL COMMENT '最近更新时间（UTC）',
 PRIMARY KEY(id),
 UNIQUE KEY uk_room_invite_target(room_id,to_user_id),
 KEY idx_invite_to(to_user_id,create_time),
 KEY idx_invite_from(from_user_id,create_time),
 KEY idx_invite_pair(from_user_id,to_user_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='待处理房间邀请（同意/拒绝/撤回/失效即删除或查询过滤）';

-- 「好友」菜单挂在“游戏空间”下；父级以内联派生表反查，不写死 menu_id；按（父级, path）判重。
-- 权限复用 game:plaza:list（读与菜单），图标 peoples 为 menu-icon.ts 已登记键；order_num=11 排在“房间(10)”之后。
INSERT INTO sys_menu(menu_name,parent_id,order_num,path,component,route_name,is_frame,is_cache,menu_type,visible,status,perms,icon,create_by,create_time)
 SELECT n.title,p.parent_id,n.sort,n.path,n.component,n.route,1,1,'C',n.hidden,'0',n.perm,n.icon,'admin',NOW()
 FROM (
  SELECT '好友' title,11 sort,'friends' path,'game/friends/index' component,'GameFriends' route,'0' hidden,'game:plaza:list' perm,'peoples' icon
 ) n
 CROSS JOIN (SELECT MIN(menu_id) parent_id FROM sys_menu WHERE parent_id=0 AND path='game') p
 WHERE p.parent_id IS NOT NULL AND NOT EXISTS(SELECT 1 FROM sys_menu m WHERE m.parent_id=p.parent_id AND m.path=n.path);

-- 给 game_player 角色授权「好友」菜单（父菜单与其余游戏菜单已由前序脚本授权）；不自动给任何用户分配该角色。
INSERT INTO sys_role_menu(role_id,menu_id)
 SELECT r.role_id,m.menu_id FROM sys_role r
 JOIN sys_menu m ON m.path='friends' AND m.component='game/friends/index'
 JOIN (SELECT MIN(menu_id) parent_id FROM sys_menu WHERE parent_id=0 AND path='game') p ON p.parent_id=m.parent_id
 WHERE r.role_key='game_player'
 AND NOT EXISTS(SELECT 1 FROM sys_role_menu rm WHERE rm.role_id=r.role_id AND rm.menu_id=m.menu_id);

-- ============================================================
-- 回滚脚本（仅注释，按需人工逐条执行；停用含好友功能的后端后执行；不影响其他游戏数据与既有菜单/表）
-- 说明：若管理员事后曾把 friends 菜单额外授予其他角色，需按 menu_id 一并清理 sys_role_menu。
-- 1) 删除 game_player 的「好友」菜单授权：
-- DELETE rm FROM sys_role_menu rm
--  JOIN sys_menu m ON m.menu_id=rm.menu_id
--  JOIN sys_role r ON r.role_id=rm.role_id AND r.role_key='game_player'
--  WHERE m.path='friends' AND m.component='game/friends/index'
--    AND m.parent_id=(SELECT parent_id FROM (SELECT MIN(menu_id) AS parent_id FROM sys_menu WHERE parent_id=0 AND path='game') p);
-- 2) 删除「好友」菜单行：
-- DELETE FROM sys_menu
--  WHERE path='friends' AND component='game/friends/index'
--    AND parent_id=(SELECT parent_id FROM (SELECT MIN(menu_id) AS parent_id FROM sys_menu WHERE parent_id=0 AND path='game') p);
-- 3) 逆序删除三张好友表（先删子表；数据不可恢复，如需保留先导出）：
-- DROP TABLE IF EXISTS game_room_invite;
-- DROP TABLE IF EXISTS game_friend_request;
-- DROP TABLE IF EXISTS game_friend;
-- ============================================================
