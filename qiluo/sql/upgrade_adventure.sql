-- 在既有游戏增量库上执行；迁移期间停止旧后端，完成后部署显式写入任务用途的新后端。
SET @qiluo_schema = DATABASE();
SET @qiluo_ddl = IF(
  (SELECT COUNT(*) FROM information_schema.COLUMNS WHERE TABLE_SCHEMA=@qiluo_schema AND TABLE_NAME='game_ai_job' AND COLUMN_NAME='kind')=0,
  'ALTER TABLE game_ai_job ADD COLUMN kind VARCHAR(16) NOT NULL DEFAULT ''DECISION'' COMMENT ''任务用途'' AFTER seat',
  'SELECT 1');
PREPARE qiluo_adventure_ddl FROM @qiluo_ddl;
EXECUTE qiluo_adventure_ddl;
DEALLOCATE PREPARE qiluo_adventure_ddl;

SET @qiluo_ddl = IF(
  (SELECT COUNT(*) FROM information_schema.COLUMNS WHERE TABLE_SCHEMA=@qiluo_schema AND TABLE_NAME='game_ai_job' AND COLUMN_NAME='request_key')=0,
  'ALTER TABLE game_ai_job ADD COLUMN request_key VARCHAR(96) NULL COMMENT ''用途内稳定请求键'' AFTER kind',
  'SELECT 1');
PREPARE qiluo_adventure_ddl FROM @qiluo_ddl;
EXECUTE qiluo_adventure_ddl;
DEALLOCATE PREPARE qiluo_adventure_ddl;

UPDATE game_ai_job SET request_key=CONCAT('turn:',version,':',seat)
 WHERE kind='DECISION' AND request_key IS NULL AND seat IS NOT NULL;

SET @qiluo_ddl = IF(
  (SELECT COUNT(*) FROM information_schema.COLUMNS WHERE TABLE_SCHEMA=@qiluo_schema AND TABLE_NAME='game_ai_job' AND COLUMN_NAME='request_key' AND IS_NULLABLE='YES')=1,
  'ALTER TABLE game_ai_job MODIFY COLUMN request_key VARCHAR(96) NOT NULL COMMENT ''用途内稳定请求键''',
  'SELECT 1');
PREPARE qiluo_adventure_ddl FROM @qiluo_ddl;
EXECUTE qiluo_adventure_ddl;
DEALLOCATE PREPARE qiluo_adventure_ddl;

SET @qiluo_ddl = IF(
  (SELECT COUNT(*) FROM information_schema.COLUMNS WHERE TABLE_SCHEMA=@qiluo_schema AND TABLE_NAME='game_ai_job' AND COLUMN_NAME='seat' AND IS_NULLABLE='NO')=1,
  'ALTER TABLE game_ai_job MODIFY COLUMN seat INT NULL COMMENT ''棋类AI席位；叙事任务为空''',
  'SELECT 1');
PREPARE qiluo_adventure_ddl FROM @qiluo_ddl;
EXECUTE qiluo_adventure_ddl;
DEALLOCATE PREPARE qiluo_adventure_ddl;

-- NULL席位不能依赖旧uk_job_turn去重，因此保留旧约束并另加用途请求键。
SET @qiluo_ddl = IF(
  (SELECT COUNT(*) FROM information_schema.STATISTICS WHERE TABLE_SCHEMA=@qiluo_schema AND TABLE_NAME='game_ai_job' AND INDEX_NAME='uk_job_request')=0,
  'ALTER TABLE game_ai_job ADD UNIQUE KEY uk_job_request(match_id,kind,request_key)',
  'SELECT 1');
PREPARE qiluo_adventure_ddl FROM @qiluo_ddl;
EXECUTE qiluo_adventure_ddl;
DEALLOCATE PREPARE qiluo_adventure_ddl;

CREATE TABLE IF NOT EXISTS game_adventure_content (
 id BIGINT NOT NULL AUTO_INCREMENT COMMENT '正文主键',
 match_id VARCHAR(36) NOT NULL COMMENT '冒险对局UUID',
 seq BIGINT NOT NULL COMMENT '提交后的对局序号',
 payload LONGTEXT NOT NULL COMMENT '已审核正文与生成来源JSON',
 create_time DATETIME NOT NULL COMMENT '创建时间',
 PRIMARY KEY(id),
 UNIQUE KEY uk_adventure_content_seq(match_id,seq),
 KEY idx_adventure_content_time(create_time)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='冒险正文分块';

SET @adventure_parent=(SELECT MIN(menu_id) FROM sys_menu WHERE parent_id=0 AND path='game');
INSERT INTO sys_menu(menu_name,parent_id,order_num,path,component,route_name,is_frame,is_cache,menu_type,visible,status,perms,icon,create_by,create_time)
 SELECT n.title,@adventure_parent,n.sort,n.path,n.component,n.route,1,1,'C','1','0','game:match:play','game','admin',NOW()
 FROM (
  SELECT '冒险工坊' title,6 sort,'adventure/create' path,'game/adventure/index' component,'AdventureCreate' route
  UNION ALL SELECT '文字冒险',7,'adventure/play/:id','game/adventure/play','AdventurePlay'
 ) n
 WHERE @adventure_parent IS NOT NULL
 AND NOT EXISTS(SELECT 1 FROM sys_menu m WHERE m.parent_id=@adventure_parent AND m.path=n.path);

INSERT INTO sys_role_menu(role_id,menu_id)
 SELECT r.role_id,m.menu_id
 FROM sys_role r
 JOIN sys_menu m ON m.parent_id=@adventure_parent AND m.path IN ('adventure/create','adventure/play/:id')
 WHERE (r.role_key='game_player' OR EXISTS(
  SELECT 1 FROM sys_role_menu old_rm JOIN sys_menu old_menu ON old_menu.menu_id=old_rm.menu_id
  WHERE old_rm.role_id=r.role_id AND old_menu.parent_id=@adventure_parent AND old_menu.path='play/:id'
 ))
 AND NOT EXISTS(SELECT 1 FROM sys_role_menu existing WHERE existing.role_id=r.role_id AND existing.menu_id=m.menu_id);
