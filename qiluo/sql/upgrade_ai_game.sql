-- 七洛AI游戏增量迁移。仅执行本文件升级现有库，禁止重跑含 DROP 的初始安装脚本。
-- 配置和规则快照使用 LONGTEXT，兼容 MySQL 5.7/8；凭证独立保存且只能为环境变量名或密文。
CREATE TABLE IF NOT EXISTS game_model_config (
 id BIGINT NOT NULL AUTO_INCREMENT COMMENT '模型配置主键',
 payload LONGTEXT NOT NULL COMMENT '不含凭证的配置JSON',
 credential TEXT COMMENT '专用环境变量名或AES-GCM密文',
 version BIGINT NOT NULL DEFAULT 0 COMMENT '配置版本',
 create_time DATETIME NOT NULL COMMENT '创建时间',
 update_time DATETIME NOT NULL COMMENT '更新时间',
 PRIMARY KEY(id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='游戏模型配置';
CREATE TABLE IF NOT EXISTS game_agent (
 id BIGINT NOT NULL AUTO_INCREMENT COMMENT '智能体主键',
 user_id BIGINT NOT NULL COMMENT '所属用户',
 payload LONGTEXT NOT NULL COMMENT '智能体偏好JSON',
 create_time DATETIME NOT NULL COMMENT '创建时间',
 update_time DATETIME NOT NULL COMMENT '更新时间',
 PRIMARY KEY(id), KEY idx_agent_user(user_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='个人游戏智能体';
CREATE TABLE IF NOT EXISTS game_match (
 id VARCHAR(36) NOT NULL COMMENT '对局UUID',
 user_id BIGINT NOT NULL COMMENT '对局拥有者',
 command_id VARCHAR(64) NOT NULL COMMENT '开局幂等命令',
 game_type VARCHAR(20) NOT NULL COMMENT '游戏类型',
 status VARCHAR(20) NOT NULL COMMENT '对局状态',
 version BIGINT NOT NULL DEFAULT 0 COMMENT 'CAS局面版本',
 payload LONGTEXT NOT NULL COMMENT '完整局面和席位配置快照',
 create_time DATETIME NOT NULL COMMENT '创建时间',
 update_time DATETIME NOT NULL COMMENT '更新时间',
 PRIMARY KEY(id), UNIQUE KEY uk_match_command(user_id,command_id),
 KEY idx_match_user(user_id,status,update_time), KEY idx_match_cleanup(status,update_time)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='游戏对局';
CREATE TABLE IF NOT EXISTS game_move (
 id BIGINT NOT NULL AUTO_INCREMENT COMMENT '动作主键',
 match_id VARCHAR(36) NOT NULL COMMENT '所属对局',
 seq BIGINT NOT NULL COMMENT '局内序号',
 command_id VARCHAR(64) NOT NULL COMMENT '动作幂等命令',
 payload LONGTEXT NOT NULL COMMENT '动作和回放快照JSON',
 create_time DATETIME NOT NULL COMMENT '动作时间',
 PRIMARY KEY(id), UNIQUE KEY uk_move_seq(match_id,seq), UNIQUE KEY uk_move_command(match_id,command_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='游戏动作事件';
CREATE TABLE IF NOT EXISTS game_ai_job (
 id VARCHAR(36) NOT NULL COMMENT '任务UUID',
 match_id VARCHAR(36) NOT NULL COMMENT '所属对局',
 user_id BIGINT NOT NULL COMMENT '所属用户',
 version BIGINT NOT NULL COMMENT '请求时局面版本',
 seat INT NOT NULL COMMENT 'AI席位',
 phase VARCHAR(20) NOT NULL COMMENT '任务阶段',
 payload LONGTEXT NOT NULL COMMENT '任务参数和公开反馈',
 lease_until DATETIME NOT NULL COMMENT '任务租约到期',
 create_time DATETIME NOT NULL COMMENT '创建时间',
 update_time DATETIME NOT NULL COMMENT '更新时间',
 PRIMARY KEY(id), UNIQUE KEY uk_job_turn(match_id,version,seat), KEY idx_job_user(user_id,phase), KEY idx_job_lease(phase,lease_until)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='游戏AI任务';
CREATE TABLE IF NOT EXISTS game_ai_call (
 id BIGINT NOT NULL AUTO_INCREMENT COMMENT '调用主键',
 user_id BIGINT NOT NULL COMMENT '调用用户',
 match_id VARCHAR(36) DEFAULT NULL COMMENT '关联对局，测试为空',
 payload LONGTEXT NOT NULL COMMENT '脱敏计量和调用结果',
 create_time DATETIME NOT NULL COMMENT '调用时间',
 PRIMARY KEY(id), KEY idx_call_user(user_id,create_time), KEY idx_call_cleanup(create_time)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='游戏模型调用记录';
CREATE TABLE IF NOT EXISTS game_ai_usage_daily (
 user_id BIGINT NOT NULL COMMENT '额度用户',
 usage_date DATE NOT NULL COMMENT '计量日期',
 calls BIGINT NOT NULL DEFAULT 0 COMMENT '已用及预留调用次数',
 tokens BIGINT NOT NULL DEFAULT 0 COMMENT '已用及预留Token',
 PRIMARY KEY(user_id,usage_date)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='游戏每日额度账本';

-- 角色不自动分配给任何已有用户；管理员在角色管理中显式授权。
INSERT INTO sys_role(role_name,role_key,role_sort,menu_check_strictly,status,del_flag,create_by,create_time,remark)
 SELECT '游戏玩家','game_player',3,1,'0','0','admin',NOW(),'仅游戏权限，不含模型管理'
 WHERE NOT EXISTS(SELECT 1 FROM sys_role WHERE role_key='game_player');
INSERT INTO sys_menu(menu_name,parent_id,order_num,path,component,route_name,is_frame,is_cache,menu_type,visible,status,perms,icon,create_by,create_time)
 SELECT '游戏空间',0,0,'game',NULL,'Game',1,1,'M','0','0','','game','admin',NOW()
 WHERE NOT EXISTS(SELECT 1 FROM sys_menu WHERE parent_id=0 AND path='game');
SET @game_parent=(SELECT MIN(menu_id) FROM sys_menu WHERE parent_id=0 AND path='game');
INSERT INTO sys_menu(menu_name,parent_id,order_num,path,component,route_name,is_frame,is_cache,menu_type,visible,status,perms,icon,create_by,create_time)
 SELECT n.title,@game_parent,n.sort,n.path,n.component,n.route,1,1,'C',n.hidden,'0',n.perm,n.icon,'admin',NOW()
 FROM (
 SELECT '游戏广场' title,1 sort,'plaza' path,'game/plaza/index' component,'GamePlaza' route,'0' hidden,'game:plaza:list' perm,'dashboard' icon
 UNION ALL SELECT '我的智能体',2,'agents','game/agents/index','GameAgents','0','game:agent:list','peoples'
 UNION ALL SELECT '对局记录',3,'history','game/history/index','GameHistory','0','game:match:query','log'
 UNION ALL SELECT '游戏详情',4,'detail/:gameType','game/detail/index','GameDetail','1','game:match:play','game'
 UNION ALL SELECT '游戏对局',5,'play/:id','game/play/index','GamePlay','1','game:match:play','game'
 ) n WHERE NOT EXISTS(SELECT 1 FROM sys_menu m WHERE m.parent_id=@game_parent AND m.path=n.path);
INSERT INTO sys_menu(menu_name,parent_id,order_num,path,menu_type,visible,status,perms,is_frame,is_cache,create_by,create_time)
 SELECT n.title,@game_parent,10,'#','F','0','0',n.perm,1,1,'admin',NOW()
 FROM (SELECT '新增智能体' title,'game:agent:add' perm UNION ALL SELECT '修改智能体','game:agent:edit' UNION ALL SELECT '删除智能体','game:agent:remove') n
 WHERE NOT EXISTS(SELECT 1 FROM sys_menu m WHERE m.perms=n.perm);
INSERT INTO sys_role_menu(role_id,menu_id)
 SELECT r.role_id,m.menu_id FROM sys_role r JOIN sys_menu m ON (m.menu_id=@game_parent OR m.parent_id=@game_parent)
 WHERE r.role_key='game_player' AND NOT EXISTS(SELECT 1 FROM sys_role_menu rm WHERE rm.role_id=r.role_id AND rm.menu_id=m.menu_id);
SET @system_parent=(SELECT MIN(menu_id) FROM sys_menu WHERE parent_id=0 AND path='system');
SET @monitor_parent=(SELECT MIN(menu_id) FROM sys_menu WHERE parent_id=0 AND path='monitor');
INSERT INTO sys_menu(menu_name,parent_id,order_num,path,component,route_name,is_frame,is_cache,menu_type,visible,status,perms,icon,create_by,create_time)
 SELECT '游戏模型',@system_parent,20,'gameModel','system/gameModel/index','GameModel',1,1,'C','0','0','system:gameModel:list','system','admin',NOW()
 WHERE @system_parent IS NOT NULL AND NOT EXISTS(SELECT 1 FROM sys_menu WHERE perms='system:gameModel:list');
INSERT INTO sys_menu(menu_name,parent_id,order_num,path,component,route_name,is_frame,is_cache,menu_type,visible,status,perms,icon,create_by,create_time)
 SELECT 'AI调用监控',@monitor_parent,20,'gameAi','monitor/gameAi/index','GameAiMonitor',1,1,'C','0','0','monitor:gameAi:list','monitor','admin',NOW()
 WHERE @monitor_parent IS NOT NULL AND NOT EXISTS(SELECT 1 FROM sys_menu WHERE perms='monitor:gameAi:list');
SET @model_parent=(SELECT MIN(menu_id) FROM sys_menu WHERE perms='system:gameModel:list');
SET @ai_monitor=(SELECT MIN(menu_id) FROM sys_menu WHERE perms='monitor:gameAi:list');
INSERT INTO sys_menu(menu_name,parent_id,order_num,path,menu_type,visible,status,perms,is_frame,is_cache,create_by,create_time)
 SELECT n.title,n.parent,1,'#','F','0','0',n.perm,1,1,'admin',NOW()
 FROM (SELECT '新增模型' title,@model_parent parent,'system:gameModel:add' perm UNION ALL SELECT '修改模型',@model_parent,'system:gameModel:edit' UNION ALL SELECT '删除模型',@model_parent,'system:gameModel:remove' UNION ALL SELECT '测试模型',@model_parent,'system:gameModel:test' UNION ALL SELECT '修改额度',@ai_monitor,'monitor:gameAi:edit') n
 WHERE n.parent IS NOT NULL AND NOT EXISTS(SELECT 1 FROM sys_menu m WHERE m.perms=n.perm);
INSERT INTO sys_config(config_name,config_key,config_value,config_type,create_by,create_time,remark)
 SELECT n.title,n.k,n.v,'Y','admin',NOW(),n.title FROM (
 SELECT '游戏AI额度' title,'sys.game.quota' k,'{"dailyCalls":1000,"dailyTokens":1000000,"rpm":30,"concurrency":1}' v
 UNION ALL SELECT '游戏对局保留天数','sys.cleanup.gameMatch','90'
 UNION ALL SELECT 'AI调用保留天数','sys.cleanup.gameAiCall','30'
 ) n WHERE NOT EXISTS(SELECT 1 FROM sys_config c WHERE c.config_key=n.k);
UPDATE sys_config SET config_value='七洛AI游戏',update_time=NOW() WHERE config_key IN('sys.site.name','sys.site.title') AND config_value IN('七洛管理系统','七洛管理系统框架');
