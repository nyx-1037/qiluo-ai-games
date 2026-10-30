package com.qiluo.common.game.api;

import com.fasterxml.jackson.databind.node.ObjectNode;
import com.qiluo.common.game.AdventureContracts.Action;
import com.qiluo.common.game.AdventureContracts.Abandon;
import com.qiluo.common.game.AdventureContracts.Create;
import java.util.List;

/** 冒险应用边界；owner 只能由认证适配层注入。 */
public interface AdventureService {
  /** 返回无隐藏剧情的四套剧本目录。 */
  List<ObjectNode> scripts();
  /** 幂等开局；生成在短事务提交后投递。 */
  ObjectNode create(long owner, Create input);
  /** 只读公开投影，绝不触发模型请求。 */
  ObjectNode match(long owner, String id);
  /** 规则裁决或受控意图解释。 */
  ObjectNode act(long owner, String id, Action input);
  /** 放弃并取消任务，释放未发送的预留。 */
  ObjectNode abandon(long owner, String id, Abandon input);
  /** 读取实际持久化正文的有界游标页。 */
  ObjectNode content(long owner, String id, long afterSeq, int limit);
}
