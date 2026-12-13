-- 联机大厅 / 匹配 / 多人参与者 / 天梯统计增量迁移。
-- 执行顺序：先 upgrade_ai_game.sql（建 game_* 与“游戏空间”父菜单）→ upgrade_adventure.sql → 本文件。
-- 本文件只新增表、配置、菜单与角色授权，不改既有表结构；全部语句逐条独立幂等。
-- 执行通道约定：每条语句可能在不同连接上单独执行，因此不使用会话变量、动态 SQL 预处理与客户端语句分隔符，全部写成可直接执行的单条幂等语句。
CREATE TABLE IF NOT EXISTS game_room (
 id VARCHAR(36) NOT NULL COMMENT '房间UUID',
 code CHAR(6) NOT NULL COMMENT '6位房间号，前导0保留，作邀请凭证',
 game_type VARCHAR(20) NOT NULL COMMENT '游戏类型',
 variant VARCHAR(16) NOT NULL DEFAULT '' COMMENT '游戏变体',
 players INT NOT NULL COMMENT '开局桌面人数，含AI补位',
 visibility VARCHAR(8) NOT NULL COMMENT 'PUBLIC公开 / PRIVATE私有',
 status VARCHAR(16) NOT NULL COMMENT 'WAITING等待 / COUNTDOWN自动开局倒计时 / PLAYING对局中',
 host_user_id BIGINT NOT NULL COMMENT '房主用户',
 ai_fill TINYINT NOT NULL DEFAULT 0 COMMENT '空位是否由AI补位',
 auto_start_at DATETIME DEFAULT NULL COMMENT '匹配房自动开局时刻，非倒计时为空',
 match_id VARCHAR(36) DEFAULT NULL COMMENT '开局后的对局UUID',
 create_time DATETIME NOT NULL COMMENT '创建时间',
 update_time DATETIME NOT NULL COMMENT '更新时间',
 PRIMARY KEY(id), UNIQUE KEY uk_room_code(code),
 KEY idx_room_list(visibility,status,game_type,create_time), KEY idx_room_match(match_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='联机房间';
CREATE TABLE IF NOT EXISTS game_room_member (
 id BIGINT NOT NULL AUTO_INCREMENT COMMENT '成员主键',
 room_id VARCHAR(36) NOT NULL COMMENT '所属房间',
 user_id BIGINT NOT NULL COMMENT '成员用户',
 seat_no INT NOT NULL COMMENT '房间内座位号，从1开始',
 ready TINYINT NOT NULL DEFAULT 0 COMMENT '是否已准备进入下一局，房主恒为1',
 hidden TINYINT NOT NULL DEFAULT 0 COMMENT '最近一次心跳是否页面隐藏',
 joined_at DATETIME NOT NULL COMMENT '加入时间',
 last_seen DATETIME NOT NULL COMMENT '最近心跳时间，判定在场',
 PRIMARY KEY(id), UNIQUE KEY uk_room_member_user(user_id), UNIQUE KEY uk_room_member_seat(room_id,seat_no)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='联机房间成员';
CREATE TABLE IF NOT EXISTS game_match_queue (
 user_id BIGINT NOT NULL COMMENT '排队用户，一人一队',
 game_type VARCHAR(20) NOT NULL COMMENT '游戏类型',
 variant VARCHAR(16) NOT NULL DEFAULT '' COMMENT '游戏变体',
 players INT NOT NULL COMMENT '目标桌面人数',
 rating INT NOT NULL COMMENT '入队时的天梯积分快照',
 hidden TINYINT NOT NULL DEFAULT 0 COMMENT '最近一次心跳是否页面隐藏',
 enqueued_at DATETIME NOT NULL COMMENT '入队时间，作为配对锚点',
 last_seen DATETIME NOT NULL COMMENT '最近心跳时间，超时出队',
 PRIMARY KEY(user_id), KEY idx_queue_pool(game_type,variant,players,enqueued_at)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='联机匹配队列';
CREATE TABLE IF NOT EXISTS game_match_player (
 id BIGINT NOT NULL AUTO_INCREMENT COMMENT '参与者主键',
 match_id VARCHAR(36) NOT NULL COMMENT '所属对局',
 user_id BIGINT NOT NULL COMMENT '真人参与者',
 seat INT NOT NULL COMMENT '对局席位号',
 outcome VARCHAR(16) DEFAULT NULL COMMENT 'WIN/LOSS/DRAW/UNFINISHED，进行中为空',
 end_reason VARCHAR(24) DEFAULT NULL COMMENT '结束原因码',
 rated TINYINT NOT NULL DEFAULT 0 COMMENT '本局是否计入天梯',
 rating_delta INT DEFAULT NULL COMMENT '本局积分变化，未结算为空',
 left_early TINYINT NOT NULL DEFAULT 0 COMMENT '是否中途离场',
 create_time DATETIME NOT NULL COMMENT '加入对局时间',
 PRIMARY KEY(id), UNIQUE KEY uk_match_player_user(match_id,user_id),
 UNIQUE KEY uk_match_player_seat(match_id,seat), KEY idx_match_player_user(user_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='对局真人参与者';
CREATE TABLE IF NOT EXISTS game_player_stats (
 game_type VARCHAR(20) NOT NULL COMMENT '游戏类型',
 user_id BIGINT NOT NULL COMMENT '用户',
 rating INT NOT NULL DEFAULT 1200 COMMENT '天梯积分',
 peak_rating INT NOT NULL DEFAULT 1200 COMMENT '历史最高积分',
 rated_played INT NOT NULL DEFAULT 0 COMMENT '计分场次',
 rated_wins INT NOT NULL DEFAULT 0 COMMENT '计分胜场',
 rated_losses INT NOT NULL DEFAULT 0 COMMENT '计分负场',
 rated_draws INT NOT NULL DEFAULT 0 COMMENT '计分平局',
 streak INT NOT NULL DEFAULT 0 COMMENT '当前连胜，负数表示连败',
 best_streak INT NOT NULL DEFAULT 0 COMMENT '历史最佳连胜',
 ai_played INT NOT NULL DEFAULT 0 COMMENT '人机正常结束场次',
 ai_wins INT NOT NULL DEFAULT 0 COMMENT '人机胜场',
 ai_losses INT NOT NULL DEFAULT 0 COMMENT '人机负场',
 ai_draws INT NOT NULL DEFAULT 0 COMMENT '人机平局',
 ai_unfinished INT NOT NULL DEFAULT 0 COMMENT '人机未完成场次，主动放弃与超时未完成合计',
 update_time DATETIME NOT NULL COMMENT '更新时间',
 PRIMARY KEY(game_type,user_id), KEY idx_stats_rating(game_type,rating),
 KEY idx_stats_ai_wins(game_type,ai_wins), KEY idx_stats_user(user_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='游戏玩家统计';
CREATE TABLE IF NOT EXISTS game_rating_log (
 id BIGINT NOT NULL AUTO_INCREMENT COMMENT '流水主键',
 match_id VARCHAR(36) NOT NULL COMMENT '所属对局',
 user_id BIGINT NOT NULL COMMENT '流水用户',
 game_type VARCHAR(20) NOT NULL COMMENT '游戏类型',
 scored TINYINT NOT NULL DEFAULT 0 COMMENT '本行是否计分',
 unscored_reason VARCHAR(32) DEFAULT NULL COMMENT '不计分原因码',
 side VARCHAR(16) NOT NULL DEFAULT '' COMMENT '阵营键，斗地主为LANDLORD/FARMER，其余每人自成阵营',
 outcome VARCHAR(16) DEFAULT NULL COMMENT 'WIN/LOSS/DRAW/UNFINISHED',
 end_reason VARCHAR(24) DEFAULT NULL COMMENT '结束原因码',
 rating_before INT NOT NULL COMMENT '结算前积分',
 delta INT NOT NULL DEFAULT 0 COMMENT '积分变化',
 rating_after INT NOT NULL COMMENT '结算后积分',
 left_early TINYINT NOT NULL DEFAULT 0 COMMENT '是否中途离场',
 rule VARCHAR(32) NOT NULL COMMENT '积分规则版本，如elo-pair-k32-v1',
 pair_detail TEXT NULL COMMENT '成对计算明细JSON，仅供内部复算',
 create_time DATETIME NOT NULL COMMENT '结算时间',
 PRIMARY KEY(id), UNIQUE KEY uk_rating_log_match_user(match_id,user_id),
 KEY idx_rating_log_user(user_id,game_type,create_time)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='天梯积分流水';
CREATE TABLE IF NOT EXISTS game_rating_pair_daily (
 game_type VARCHAR(20) NOT NULL COMMENT '游戏类型',
 rating_day DATE NOT NULL COMMENT 'UTC自然日',
 user_low BIGINT NOT NULL COMMENT '较小的user_id',
 user_high BIGINT NOT NULL COMMENT '较大的user_id',
 cnt INT NOT NULL DEFAULT 0 COMMENT '当日同对局计数，含因上限被跳过的对局',
 PRIMARY KEY(game_type,rating_day,user_low,user_high)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='同一对手每日计分局计数';

-- 9 个配置键：上榜门槛、防刷上限与大厅/匹配/对局超时；不写死主键，键存在即跳过。
-- 直接改库后需删除 Redis 的 sys_config:<键> 才立即生效；越界或无法解析由后端回落默认值。
INSERT INTO sys_config(config_name,config_key,config_value,config_type,create_by,create_time,remark)
 SELECT n.title,n.k,n.v,'Y','admin',NOW(),n.title FROM (
 SELECT '天梯上榜门槛（计分局数）' title,'sys.game.rating.minRatedGames' k,'5' v
 UNION ALL SELECT '同一对手每日计分局上限（0=不限）','sys.game.rating.sameOpponentDailyCap','5'
 UNION ALL SELECT '匹配队列离线秒数','sys.game.queue.offlineSeconds','90'
 UNION ALL SELECT '房间离线秒数','sys.game.room.offlineSeconds','90'
 UNION ALL SELECT '多人对局掉线秒数','sys.game.match.offlineSeconds','120'
 UNION ALL SELECT '多人回合时限秒数（0=关闭）','sys.game.match.turnSeconds','180'
 UNION ALL SELECT '多人局全员离线作废分钟','sys.game.match.allOfflineMinutes','10'
 UNION ALL SELECT '多人局无走子过期小时','sys.game.match.idleHours','24'
 UNION ALL SELECT '单人局无走子过期天数（0=永不）','sys.game.match.soloIdleDays','14'
 ) n WHERE NOT EXISTS(SELECT 1 FROM sys_config c WHERE c.config_key=n.k);

-- 3 个菜单挂在“游戏空间”下；父级以内联派生表反查，不写死 id。按（父级, path）判重，逐行幂等。
-- 联机大厅/排行榜复用 game:plaza:list（可见），房间隐藏并复用 game:match:play；图标只用 menu-icon.ts 已登记的键。
INSERT INTO sys_menu(menu_name,parent_id,order_num,path,component,route_name,is_frame,is_cache,menu_type,visible,status,perms,icon,create_by,create_time)
 SELECT n.title,p.parent_id,n.sort,n.path,n.component,n.route,1,1,'C',n.hidden,'0',n.perm,n.icon,'admin',NOW()
 FROM (
  SELECT '联机大厅' title,8 sort,'lobby' path,'game/lobby/index' component,'GameLobby' route,'0' hidden,'game:plaza:list' perm,'peoples' icon
  UNION ALL SELECT '排行榜',9,'leaderboard','game/leaderboard/index','GameLeaderboard','0','game:plaza:list','log'
  UNION ALL SELECT '房间',10,'room/:id','game/room/index','GameRoom','1','game:match:play','online'
 ) n
 CROSS JOIN (SELECT MIN(menu_id) parent_id FROM sys_menu WHERE parent_id=0 AND path='game') p
 WHERE p.parent_id IS NOT NULL AND NOT EXISTS(SELECT 1 FROM sys_menu m WHERE m.parent_id=p.parent_id AND m.path=n.path);

-- 给 game_player 授权上述三个菜单（父菜单已由 upgrade_ai_game.sql 授权）；已有授权跳过。
INSERT INTO sys_role_menu(role_id,menu_id)
 SELECT r.role_id,m.menu_id FROM sys_role r
 JOIN sys_menu m ON m.path IN('lobby','leaderboard','room/:id')
 JOIN (SELECT MIN(menu_id) parent_id FROM sys_menu WHERE parent_id=0 AND path='game') p ON p.parent_id=m.parent_id
 WHERE r.role_key='game_player'
 AND NOT EXISTS(SELECT 1 FROM sys_role_menu rm WHERE rm.role_id=r.role_id AND rm.menu_id=m.menu_id);
