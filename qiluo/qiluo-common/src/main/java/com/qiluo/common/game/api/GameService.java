package com.qiluo.common.game.api;

import com.fasterxml.jackson.databind.node.ObjectNode;
import com.qiluo.common.game.GameContracts.*;
import java.util.List;

/** 个人资源统一传入认证用户，不接受客户端身份。 */
public interface GameService {
  List<ObjectNode> catalog();
  ObjectNode catalog(String type);
  List<ObjectNode> agents(long owner);
  ObjectNode saveAgent(long owner, Agent input, boolean update);
  void deleteAgent(long owner, long id);
  ObjectNode create(long owner, CreateMatch input);
  List<ObjectNode> matches(long owner);
  ObjectNode match(long owner, String id);
  ObjectNode act(long owner, String id, Command input);
  ObjectNode requestAi(long owner, String id, long version);
  ObjectNode autopilot(long owner, String id, Autopilot input);
  ObjectNode settings(long owner, String id, Settings input);
  ObjectNode abandon(long owner, String id);
  ObjectNode replay(long owner, String id);
}
