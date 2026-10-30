package com.qiluo.common.game.api;

import com.fasterxml.jackson.databind.node.ObjectNode;
import com.qiluo.common.game.GameContracts.ModelInput;
import com.qiluo.common.game.GameContracts.Quota;
import java.util.List;
import java.util.concurrent.CompletableFuture;

/** 管理配置与个人可选模型的独立投影。 */
public interface GameModelService {
  List<ObjectNode> models(boolean administrator);
  ObjectNode save(ModelInput input, boolean update);
  void delete(long id);
  CompletableFuture<String> test(long owner, long id);
  List<ObjectNode> calls();
  ObjectNode quota(long owner);
  ObjectNode saveQuota(long owner, Quota input);
}
