package com.qiluo.system.game.engine;

import static com.qiluo.system.game.engine.EngineSupport.action;
import static com.qiluo.system.game.engine.EngineSupport.active;
import static com.qiluo.system.game.engine.EngineSupport.base;
import static com.qiluo.system.game.engine.EngineSupport.fields;
import static com.qiluo.system.game.engine.EngineSupport.finish;
import static com.qiluo.system.game.engine.EngineSupport.first;
import static com.qiluo.system.game.engine.EngineSupport.integer;
import static com.qiluo.system.game.engine.EngineSupport.object;
import static com.qiluo.system.game.engine.EngineSupport.projection;
import static com.qiluo.system.game.engine.EngineSupport.require;
import static com.qiluo.system.game.engine.EngineSupport.seat;
import static com.qiluo.system.game.engine.EngineSupport.turn;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.JsonNodeFactory;
import com.fasterxml.jackson.databind.node.ObjectNode;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Random;

/**
 * 服务端权威的 AI 狼人杀规则引擎：夜晚按角色分三个子阶段，白天讨论后投票放逐。
 *
 * <p>夜晚固定为狼人袭击、预言家查验、女巫用药三个子阶段，每个子阶段恰好由序号最小的存活该角色席位行动，
 * 该角色无人存活时跳过；三个子阶段走完后统一结算夜晚。角色表、查验记录、药水、夜间目标、怀疑度与聊天序号
 * 只保存在私有对象 {@code private} 中，任何视图都不得包含它。随机性仅来自 {@code initial} 的种子。
 */
public final class WerewolfEngine implements GameEngine {
  private static final String TYPE = "WEREWOLF";
  private static final String NIGHT_ACTION = "WEREWOLF_NIGHT";
  private static final String SPEAK_ACTION = "WEREWOLF_SPEAK";
  private static final String VOTE_ACTION = "WEREWOLF_VOTE";
  private static final String WOLF = "WOLF";
  private static final String SEER = "SEER";
  private static final String WITCH = "WITCH";
  private static final String VILLAGER = "VILLAGER";
  private static final String WOLVES = "WOLVES";
  private static final String VILLAGE = "VILLAGE";
  private static final List<String> STEPS = List.of(WOLF, SEER, WITCH);
  private static final Map<Integer, List<String>> ROLE_SETS =
      Map.of(
          6, List.of(WOLF, WOLF, SEER, WITCH, VILLAGER, VILLAGER),
          8, List.of(WOLF, WOLF, WOLF, SEER, WITCH, VILLAGER, VILLAGER, VILLAGER));
  /** 聊天记录只保留最近若干条，避免对局状态无限增长。 */
  private static final int CHAT_LIMIT = 120;
  private static final int MESSAGE_LIMIT = 240;
  /** 预言家对已查验目标的权重修正：查实为狼人加、查实为好人减。 */
  private static final int SEER_WEIGHT = 60;

  @Override
  public String type() {
    return TYPE;
  }

  /** 委托带变体的入口，狼人杀只有六人或八人两种人数。 */
  @Override
  public ObjectNode initial(int playerCount, long seed) {
    return initial(playerCount, seed, null);
  }

  /** 用服务端种子洗牌角色表，种子相同则角色分配完全一致。 */
  @Override
  public ObjectNode initial(int playerCount, long seed, String variant) {
    require(playerCount == 6 || playerCount == 8, "狼人杀仅支持 6 或 8 人");
    require(variant == null || variant.isEmpty() || variant.equals(String.valueOf(playerCount)),
        "狼人杀变体与人数不一致");
    List<String> roles = new ArrayList<>(ROLE_SETS.get(playerCount));
    Random random = new Random(seed);
    for (int index = roles.size() - 1; index > 0; index--) {
      Collections.swap(roles, index, random.nextInt(index + 1));
    }
    ObjectNode state = base(TYPE, "NIGHT");
    ObjectNode view = state.putObject("werewolf");
    view.put("day", 1).put("phase", "NIGHT").put("step", WOLF);
    ArrayNode alive = view.putArray("alive");
    ArrayNode players = view.putArray("players");
    for (int seat = 0; seat < playerCount; seat++) {
      alive.add(true);
      players.add(object().put("seat", seat).put("alive", true).put("votes", 0));
    }
    view.putArray("chat");
    view.putArray("speechOrder");
    view.putArray("voteOrder");
    view.putObject("votes");
    view.putArray("lastDeaths");
    view.put("winReason", "");
    view.putNull("winnerTeam");
    ObjectNode secret = state.putObject("private");
    ArrayNode roleArray = secret.putArray("roles");
    roles.forEach(roleArray::add);
    secret.putArray("seerChecks");
    secret.putObject("witch").put("antidote", true).put("poison", true);
    secret.putObject("night").put("wolfTarget", -1).put("seerTarget", -1)
        .put("save", false).put("poisonTarget", -1);
    ArrayNode suspicion = secret.putArray("suspicion");
    for (int seat = 0; seat < playerCount; seat++) {
      suspicion.add(0);
    }
    secret.put("chatSeq", 1);
    beginNight(state);
    return state;
  }

  /** 仅当前行动席位在未终局时返回合法动作；夜晚按子阶段与角色给出。 */
  @Override
  public List<ObjectNode> legalActions(ObjectNode state, int seat) {
    int count = count(state);
    seat(state, TYPE, seat, count);
    List<ObjectNode> actions = new ArrayList<>();
    if (!active(state, seat)) {
      return actions;
    }
    ObjectNode view = werewolf(state);
    String phase = view.path("phase").asText();
    if ("NIGHT".equals(phase)) {
      String step = view.path("step").asText();
      String role = role(state, seat);
      if (!step.equals(role)) {
        return actions;
      }
      if (WOLF.equals(step)) {
        for (int target : aliveSeats(state)) {
          if (!WOLF.equals(role(state, target))) {
            actions.add(action(NIGHT_ACTION).put("targetSeat", target));
          }
        }
      } else if (SEER.equals(step)) {
        for (int target : aliveSeats(state)) {
          if (target != seat) {
            actions.add(action(NIGHT_ACTION).put("targetSeat", target));
          }
        }
      } else {
        JsonNode witch = secret(state).path("witch");
        int victim = night(state).path("wolfTarget").asInt(-1);
        boolean antidote = witch.path("antidote").asBoolean();
        boolean poison = witch.path("poison").asBoolean();
        List<Boolean> saves = antidote && victim >= 0 ? List.of(true, false) : List.of(false);
        for (boolean save : saves) {
          actions.add(action(NIGHT_ACTION).put("save", save));
          if (poison) {
            for (int target : aliveSeats(state)) {
              if (target != seat) {
                actions.add(action(NIGHT_ACTION).put("save", save).put("poisonTarget", target));
              }
            }
          }
        }
      }
    } else if ("DISCUSSION".equals(phase)) {
      for (int target : aliveSeats(state)) {
        if (target != seat) {
          actions.add(action(SPEAK_ACTION).put("targetSeat", target));
        }
      }
      actions.add(action(SPEAK_ACTION));
    } else if ("VOTE".equals(phase)) {
      for (int target : aliveSeats(state)) {
        if (target != seat) {
          actions.add(action(VOTE_ACTION).put("targetSeat", target));
        }
      }
    }
    return actions;
  }

  /** 深复制后校验并执行；非法输入不影响调用方的局面与动作。 */
  @Override
  public ObjectNode apply(ObjectNode state, int seat, ObjectNode action) {
    require(state != null, "局面不能为空");
    ObjectNode next = state.deepCopy();
    int count = count(next);
    turn(next, TYPE, seat, count);
    String phase = werewolf(next).path("phase").asText();
    if ("NIGHT".equals(phase)) {
      fields(action, NIGHT_ACTION, "targetSeat", "save", "poisonTarget");
      applyNight(next, seat, action, count);
    } else if ("DISCUSSION".equals(phase)) {
      fields(action, SPEAK_ACTION, "targetSeat", "message");
      applySpeech(next, seat, action, count);
    } else if ("VOTE".equals(phase)) {
      fields(action, VOTE_ACTION, "targetSeat");
      applyVote(next, seat, action, count);
    } else {
      require(false, "当前阶段不能行动");
    }
    return next;
  }

  /** 白名单投影：公开局面加上本人身份与合法动作，绝不包含私有对象。 */
  @Override
  public ObjectNode view(ObjectNode state, int seat) {
    int count = count(state);
    seat(state, TYPE, seat, count);
    ObjectNode source = werewolf(state);
    ObjectNode result = projection(state);
    ObjectNode visible = result.putObject("werewolf");
    visible.put("day", source.path("day").asInt()).put("phase", source.path("phase").asText());
    String step = source.path("step").asText();
    if (step.isEmpty()) {
      visible.putNull("step");
    } else {
      visible.put("step", step);
    }
    ArrayNode alive = visible.putArray("alive");
    for (JsonNode value : source.path("alive")) {
      alive.add(value.asBoolean());
    }
    boolean finished = state.path("finished").asBoolean();
    ArrayNode players = visible.putArray("players");
    for (JsonNode player : source.path("players")) {
      ObjectNode item = object().put("seat", player.path("seat").asInt())
          .put("alive", player.path("alive").asBoolean()).put("votes", player.path("votes").asInt());
      if (finished || !player.path("alive").asBoolean()) {
        item.put("role", role(state, player.path("seat").asInt()));
      }
      players.add(item);
    }
    ArrayNode chat = visible.putArray("chat");
    for (JsonNode message : source.path("chat")) {
      ObjectNode item = object().put("id", message.path("id").asInt())
          .put("kind", message.path("kind").asText()).put("day", message.path("day").asInt())
          .put("text", message.path("text").asText());
      if (message.has("seat")) {
        item.put("seat", message.path("seat").asInt());
      }
      if (message.has("targetSeat")) {
        item.put("targetSeat", message.path("targetSeat").asInt());
      }
      chat.add(item);
    }
    ArrayNode speechOrder = visible.putArray("speechOrder");
    for (JsonNode value : source.path("speechOrder")) {
      speechOrder.add(value.asInt());
    }
    ArrayNode voteOrder = visible.putArray("voteOrder");
    for (JsonNode value : source.path("voteOrder")) {
      voteOrder.add(value.asInt());
    }
    ObjectNode votes = visible.putObject("votes");
    JsonNode sourceVotes = source.path("votes");
    sourceVotes.fieldNames().forEachRemaining(name -> votes.put(name, sourceVotes.path(name).asInt()));
    ArrayNode lastDeaths = visible.putArray("lastDeaths");
    for (JsonNode value : source.path("lastDeaths")) {
      lastDeaths.add(value.asInt());
    }
    visible.put("winReason", source.path("winReason").asText());
    if (source.path("winnerTeam").isTextual()) {
      visible.put("winnerTeam", source.path("winnerTeam").asText());
    } else {
      visible.putNull("winnerTeam");
    }
    String role = role(state, seat);
    ObjectNode you = visible.putObject("you").put("role", role);
    ArrayNode teammates = you.putArray("teammates");
    if (WOLF.equals(role)) {
      for (int other = 0; other < count; other++) {
        if (other != seat && WOLF.equals(role(state, other))) {
          teammates.add(other);
        }
      }
    }
    ArrayNode checks = you.putArray("seerChecks");
    if (SEER.equals(role)) {
      for (JsonNode check : secret(state).path("seerChecks")) {
        checks.add(object().put("seat", check.path("seat").asInt())
            .put("wolf", check.path("wolf").asBoolean()).put("day", check.path("day").asInt()));
      }
    }
    boolean witch = WITCH.equals(role);
    JsonNode potions = secret(state).path("witch");
    you.putObject("witch")
        .put("antidote", witch && potions.path("antidote").asBoolean())
        .put("poison", witch && potions.path("poison").asBoolean());
    int victim = night(state).path("wolfTarget").asInt(-1);
    if (witch && WITCH.equals(source.path("step").asText()) && victim >= 0) {
      you.put("witchVictim", victim);
    }
    visible.putArray("actions").addAll(legalActions(state, seat));
    return result;
  }

  /**
   * 确定性本地策略：只依赖怀疑度、角色与查验记录，取评分最高的合法目标，并列取序号最小。
   *
   * <p>发言不附带正文，由引擎按角色生成兜底发言；返回动作一定属于合法动作。
   */
  @Override
  public ObjectNode chooseLocal(ObjectNode state, int seat, String personality, int difficulty) {
    int count = count(state);
    seat(state, TYPE, seat, count);
    require(active(state, seat), "当前席位没有合法动作");
    List<ObjectNode> legal = legalActions(state, seat);
    first(legal);
    ObjectNode desired;
    String phase = werewolf(state).path("phase").asText();
    if ("NIGHT".equals(phase)) {
      String step = werewolf(state).path("step").asText();
      if (WOLF.equals(step)) {
        desired = action(NIGHT_ACTION).put("targetSeat", pick(state, seat, targets(state, seat, true)));
      } else if (SEER.equals(step)) {
        desired = action(NIGHT_ACTION).put("targetSeat", pick(state, seat, unchecked(state, seat)));
      } else {
        desired = witchAction(state, seat);
      }
    } else if ("DISCUSSION".equals(phase)) {
      int target = pick(state, seat, targets(state, seat, WOLF.equals(role(state, seat))));
      desired = target >= 0 ? action(SPEAK_ACTION).put("targetSeat", target) : action(SPEAK_ACTION);
    } else if ("VOTE".equals(phase)) {
      int target = pick(state, seat, targets(state, seat, WOLF.equals(role(state, seat))));
      desired = target >= 0 ? action(VOTE_ACTION).put("targetSeat", target) : action(VOTE_ACTION);
    } else {
      require(false, "当前席位没有合法动作");
      return null;
    }
    for (ObjectNode candidate : legal) {
      if (candidate.equals(desired)) {
        return candidate;
      }
    }
    return legal.get(0);
  }

  /** 女巫只在被袭击者是自己且解药可用时救人，毒药只用在怀疑度大于零的目标上。 */
  private static ObjectNode witchAction(ObjectNode state, int seat) {
    JsonNode potions = secret(state).path("witch");
    int victim = night(state).path("wolfTarget").asInt(-1);
    boolean save = potions.path("antidote").asBoolean() && victim == seat;
    int poisonTarget = -1;
    if (potions.path("poison").asBoolean()) {
      List<Integer> pool = new ArrayList<>();
      for (int candidate : targets(state, seat, false)) {
        if (save && candidate == victim) {
          continue;
        }
        if (suspicion(state, candidate) > 0) {
          pool.add(candidate);
        }
      }
      poisonTarget = pick(state, seat, pool);
    }
    ObjectNode result = action(NIGHT_ACTION).put("save", save);
    if (poisonTarget >= 0) {
      result.put("poisonTarget", poisonTarget);
    }
    return result;
  }

  /** 夜晚行动：按子阶段校验字段并写入私有夜间目标。 */
  private static void applyNight(ObjectNode state, int seat, ObjectNode intent, int count) {
    String step = werewolf(state).path("step").asText();
    require(step.equals(role(state, seat)), "当前席位与夜晚子阶段不匹配");
    ObjectNode night = night(state);
    if (WOLF.equals(step)) {
      require(!intent.has("save") && !intent.has("poisonTarget"), "狼人夜间只能选择袭击目标");
      require(intent.has("targetSeat"), "请选择袭击目标");
      int target = integer(intent, "targetSeat", 0, count - 1);
      require(alive(state, target) && !WOLF.equals(role(state, target)), "只能袭击存活的非狼人");
      night.put("wolfTarget", target);
    } else if (SEER.equals(step)) {
      require(!intent.has("save") && !intent.has("poisonTarget"), "预言家夜间只能选择查验目标");
      require(intent.has("targetSeat"), "请选择查验目标");
      int target = integer(intent, "targetSeat", 0, count - 1);
      require(target != seat && alive(state, target), "必须查验存活的另一名玩家");
      night.put("seerTarget", target);
    } else if (WITCH.equals(step)) {
      require(!intent.has("targetSeat"), "女巫夜间不能选择袭击目标");
      JsonNode potions = secret(state).path("witch");
      if (intent.has("save")) {
        require(intent.get("save").isBoolean(), "解药选择不合法");
      }
      boolean save = intent.path("save").asBoolean(false);
      require(!save || potions.path("antidote").asBoolean(), "解药已经用完");
      if (intent.has("poisonTarget")) {
        require(potions.path("poison").asBoolean(), "毒药已经用完");
        int target = integer(intent, "poisonTarget", 0, count - 1);
        require(target != seat && alive(state, target), "毒药目标必须存活且不是自己");
        night.put("poisonTarget", target);
      }
      night.put("save", save);
    } else {
      require(false, "夜晚子阶段不合法");
    }
    advanceNight(state, nextStep(step));
  }

  /** 白天发言：可关注一名其他存活席位，正文为空时使用角色化兜底发言。 */
  private static void applySpeech(ObjectNode state, int seat, ObjectNode intent, int count) {
    int target = -1;
    if (intent.has("targetSeat")) {
      target = integer(intent, "targetSeat", 0, count - 1);
      require(target != seat && alive(state, target), "发言关注目标无效");
    }
    String message = "";
    if (intent.has("message")) {
      JsonNode value = intent.get("message");
      require(value.isTextual() && value.textValue().length() <= MESSAGE_LIMIT, "发言正文无效");
      message = value.textValue().trim();
    }
    String text = message.isEmpty() ? fallbackSpeech(role(state, seat), target) : message;
    pushChat(state, "SPEECH", text, seat, target);
    if (target >= 0) {
      bump(state, target, 1);
    }
    ObjectNode view = werewolf(state);
    ArrayNode speechOrder = (ArrayNode) view.path("speechOrder");
    removeSeat(speechOrder, seat);
    if (speechOrder.isEmpty()) {
      view.put("phase", "VOTE").put("step", "");
      state.put("phase", "VOTE");
      ArrayNode voteOrder = (ArrayNode) view.path("voteOrder");
      voteOrder.removeAll();
      aliveSeats(state).forEach(voteOrder::add);
      view.putObject("votes");
      for (JsonNode player : view.path("players")) {
        ((ObjectNode) player).put("votes", 0);
      }
      state.put("turn", voteOrder.path(0).asInt(-1));
      pushChat(state, "SYSTEM", "发言结束，开始投票。");
    } else {
      state.put("turn", speechOrder.path(0).asInt(-1));
    }
  }

  /** 投票：全部存活席位投完后统计票数，唯一最高票被放逐，平票则无人出局。 */
  private static void applyVote(ObjectNode state, int seat, ObjectNode intent, int count) {
    require(intent.has("targetSeat"), "投票目标无效");
    int target = integer(intent, "targetSeat", 0, count - 1);
    require(target != seat && alive(state, target), "只能投给存活的另一名玩家");
    ObjectNode view = werewolf(state);
    ((ObjectNode) view.path("votes")).put(String.valueOf(seat), target);
    ObjectNode player = (ObjectNode) view.path("players").path(target);
    player.put("votes", player.path("votes").asInt() + 1);
    bump(state, target, 2);
    pushChat(state, "VOTE", (seat + 1) + " 号 → " + (target + 1) + " 号", seat, target);
    ArrayNode voteOrder = (ArrayNode) view.path("voteOrder");
    removeSeat(voteOrder, seat);
    if (!voteOrder.isEmpty()) {
      state.put("turn", voteOrder.path(0).asInt(-1));
      return;
    }
    Map<Integer, Integer> counts = new LinkedHashMap<>();
    for (JsonNode value : view.path("votes")) {
      counts.merge(value.asInt(), 1, Integer::sum);
    }
    int max = 0;
    for (int value : counts.values()) {
      max = Math.max(max, value);
    }
    int exiled = -1;
    int top = 0;
    for (Map.Entry<Integer, Integer> entry : counts.entrySet()) {
      if (entry.getValue() == max) {
        exiled = entry.getKey();
        top++;
      }
    }
    if (exiled >= 0 && top == 1) {
      kill(state, exiled);
      pushChat(state, "DEATH", (exiled + 1) + " 号被放逐，身份是" + roleName(role(state, exiled)) + "。",
          -1, exiled);
      if (checkWin(state)) {
        return;
      }
    } else {
      pushChat(state, "REVEAL", "平票，本轮无人被放逐。");
    }
    view.put("day", view.path("day").asInt() + 1);
    beginNight(state);
  }

  /** 夜晚开局：清空票数与顺序、复位夜间目标，并定位到第一个有存活行动者的子阶段。 */
  private static void beginNight(ObjectNode state) {
    ObjectNode view = werewolf(state);
    view.put("phase", "NIGHT").put("step", WOLF);
    state.put("phase", "NIGHT");
    view.putObject("votes");
    ((ArrayNode) view.path("voteOrder")).removeAll();
    ((ArrayNode) view.path("speechOrder")).removeAll();
    ((ArrayNode) view.path("lastDeaths")).removeAll();
    for (JsonNode player : view.path("players")) {
      ((ObjectNode) player).put("votes", 0);
    }
    resetNight(state);
    pushChat(state, "NIGHT", "第 " + view.path("day").asInt() + " 天 · 天黑请闭眼。");
    advanceNight(state, WOLF);
  }

  /** 依次寻找仍有存活行动者的子阶段，全部跳过时直接结算夜晚。 */
  private static void advanceNight(ObjectNode state, String from) {
    int start = from == null ? STEPS.size() : STEPS.indexOf(from);
    for (int index = Math.max(0, start); index < STEPS.size(); index++) {
      int actor = actor(state, STEPS.get(index));
      if (actor >= 0) {
        werewolf(state).put("step", STEPS.get(index));
        state.put("turn", actor);
        return;
      }
    }
    resolveNight(state);
  }

  /** 夜晚结算：写入查验记录、消耗药水、结算死亡并检查胜负，未结束则进入白天讨论。 */
  private static void resolveNight(ObjectNode state) {
    ObjectNode view = werewolf(state);
    ObjectNode night = night(state);
    int seerTarget = night.path("seerTarget").asInt(-1);
    if (seerTarget >= 0) {
      ArrayNode checks = (ArrayNode) secret(state).path("seerChecks");
      checks.add(object().put("seat", seerTarget)
          .put("wolf", WOLF.equals(role(state, seerTarget)))
          .put("day", view.path("day").asInt()));
    }
    ObjectNode potions = (ObjectNode) secret(state).path("witch");
    boolean save = night.path("save").asBoolean();
    if (save) {
      potions.put("antidote", false);
    }
    int wolfTarget = night.path("wolfTarget").asInt(-1);
    int poisonTarget = night.path("poisonTarget").asInt(-1);
    if (poisonTarget >= 0) {
      potions.put("poison", false);
    }
    List<Integer> deaths = new ArrayList<>();
    if (wolfTarget >= 0 && !save && alive(state, wolfTarget)) {
      deaths.add(wolfTarget);
    }
    if (poisonTarget >= 0 && alive(state, poisonTarget) && !deaths.contains(poisonTarget)) {
      deaths.add(poisonTarget);
    }
    for (int dead : deaths) {
      kill(state, dead);
      pushChat(state, "DEATH", (dead + 1) + " 号倒下了，身份是" + roleName(role(state, dead)) + "。",
          -1, dead);
    }
    ArrayNode lastDeaths = (ArrayNode) view.path("lastDeaths");
    lastDeaths.removeAll();
    deaths.forEach(lastDeaths::add);
    resetNight(state);
    if (deaths.isEmpty()) {
      pushChat(state, "SYSTEM", "昨夜是平安夜。");
    }
    if (checkWin(state)) {
      return;
    }
    view.put("phase", "DISCUSSION").put("step", "");
    state.put("phase", "DISCUSSION");
    List<Integer> seats = aliveSeats(state);
    int start = (view.path("day").asInt() - 1) % Math.max(1, seats.size());
    ArrayNode speechOrder = (ArrayNode) view.path("speechOrder");
    speechOrder.removeAll();
    for (int index = 0; index < seats.size(); index++) {
      speechOrder.add(seats.get((start + index) % seats.size()));
    }
    ((ArrayNode) view.path("voteOrder")).removeAll();
    view.putObject("votes");
    state.put("turn", speechOrder.path(0).asInt(-1));
    pushChat(state, "SYSTEM", "第 " + view.path("day").asInt() + " 天 · 白天讨论，按座位顺序发言。");
  }

  /** 存活狼人为零则好人胜，狼人数不少于好人数则狼人胜。 */
  private static boolean checkWin(ObjectNode state) {
    List<Integer> alive = aliveSeats(state);
    int wolves = 0;
    for (int seat : alive) {
      if (WOLF.equals(role(state, seat))) {
        wolves++;
      }
    }
    int good = alive.size() - wolves;
    if (wolves == 0) {
      conclude(state, VILLAGE, "狼人全部出局");
      return true;
    }
    if (wolves >= good) {
      conclude(state, WOLVES, "狼人人数不少于好人");
      return true;
    }
    return false;
  }

  /** 终局：公开全部角色、清空票数与顺序，并写入胜负结论。 */
  private static void conclude(ObjectNode state, String team, String reason) {
    ObjectNode view = werewolf(state);
    int count = count(state);
    int winner = -1;
    ArrayNode players = (ArrayNode) view.path("players");
    for (int seat = 0; seat < count; seat++) {
      String role = role(state, seat);
      ((ObjectNode) players.path(seat)).put("role", role).put("votes", 0);
      if (winner < 0 && team.equals(teamOf(role))) {
        winner = seat;
      }
    }
    view.putObject("votes");
    ((ArrayNode) view.path("voteOrder")).removeAll();
    ((ArrayNode) view.path("speechOrder")).removeAll();
    view.put("step", "").put("winnerTeam", team).put("winReason", reason);
    finish(state, winner);
    view.put("phase", "FINISHED");
    pushChat(state, "REVEAL",
        "游戏结束：" + (WOLVES.equals(team) ? "狼人阵营" : "好人阵营") + "获胜（" + reason + "）。");
  }

  /** 追加聊天记录并封顶，序号自增保存在私有状态里。 */
  private static void pushChat(ObjectNode state, String kind, String text, int seat, int target) {
    ObjectNode view = werewolf(state);
    ObjectNode secret = secret(state);
    JsonNode chatNode = view.path("chat");
    require(chatNode.isArray(), "狼人杀聊天记录缺失");
    ArrayNode chat = (ArrayNode) chatNode;
    int id = secret.path("chatSeq").asInt();
    secret.put("chatSeq", id + 1);
    ObjectNode message = object().put("id", id).put("kind", kind)
        .put("day", view.path("day").asInt()).put("text", text);
    if (seat >= 0) {
      message.put("seat", seat);
    }
    if (target >= 0) {
      message.put("targetSeat", target);
    }
    chat.add(message);
    while (chat.size() > CHAT_LIMIT) {
      chat.remove(0);
    }
  }

  private static void pushChat(ObjectNode state, String kind, String text) {
    pushChat(state, kind, text, -1, -1);
  }

  /** 出局：更新存活标记并公开身份。 */
  private static void kill(ObjectNode state, int seat) {
    ObjectNode view = werewolf(state);
    ((ArrayNode) view.path("alive")).set(seat, JsonNodeFactory.instance.booleanNode(false));
    ((ObjectNode) view.path("players").path(seat)).put("alive", false).put("role", role(state, seat));
  }

  private static void bump(ObjectNode state, int target, int delta) {
    ArrayNode suspicion = (ArrayNode) secret(state).path("suspicion");
    suspicion.set(target,
        JsonNodeFactory.instance.numberNode(suspicion.path(target).asInt() + delta));
  }

  private static void resetNight(ObjectNode state) {
    night(state).put("wolfTarget", -1).put("seerTarget", -1).put("save", false)
        .put("poisonTarget", -1);
  }

  private static void removeSeat(ArrayNode order, int seat) {
    for (int index = order.size() - 1; index >= 0; index--) {
      if (order.path(index).asInt() == seat) {
        order.remove(index);
      }
    }
  }

  private static String nextStep(String step) {
    int index = STEPS.indexOf(step);
    return index >= 0 && index + 1 < STEPS.size() ? STEPS.get(index + 1) : null;
  }

  /** 子阶段的行动席位：序号最小的存活该角色席位。 */
  private static int actor(ObjectNode state, String role) {
    JsonNode roles = secret(state).path("roles");
    for (int seat = 0; seat < roles.size(); seat++) {
      if (role.equals(roles.path(seat).asText()) && alive(state, seat)) {
        return seat;
      }
    }
    return -1;
  }

  private static List<Integer> aliveSeats(ObjectNode state) {
    List<Integer> result = new ArrayList<>();
    JsonNode alive = werewolf(state).path("alive");
    for (int seat = 0; seat < alive.size(); seat++) {
      if (alive.path(seat).asBoolean()) {
        result.add(seat);
      }
    }
    return result;
  }

  /** 候选目标：其他存活席位；狼人不针对狼人。 */
  private static List<Integer> targets(ObjectNode state, int seat, boolean avoidWolves) {
    List<Integer> result = new ArrayList<>();
    for (int candidate : aliveSeats(state)) {
      if (candidate != seat && !(avoidWolves && WOLF.equals(role(state, candidate)))) {
        result.add(candidate);
      }
    }
    return result;
  }

  /** 预言家优先查验尚未查验的目标，全部查验过时才回退到全部候选。 */
  private static List<Integer> unchecked(ObjectNode state, int seat) {
    List<Integer> pool = new ArrayList<>();
    for (int candidate : targets(state, seat, false)) {
      if (!checked(state, candidate)) {
        pool.add(candidate);
      }
    }
    return pool.isEmpty() ? targets(state, seat, false) : pool;
  }

  private static boolean checked(ObjectNode state, int seat) {
    for (JsonNode check : secret(state).path("seerChecks")) {
      if (check.path("seat").asInt() == seat) {
        return true;
      }
    }
    return false;
  }

  private static int score(ObjectNode state, int seat, int target) {
    int value = suspicion(state, target);
    if (SEER.equals(role(state, seat))) {
      for (JsonNode check : secret(state).path("seerChecks")) {
        if (check.path("seat").asInt() == target) {
          value += check.path("wolf").asBoolean() ? SEER_WEIGHT : -SEER_WEIGHT;
        }
      }
    }
    return value;
  }

  /** 取评分最高的目标；候选按席位升序排列，因此并列时取序号最小。 */
  private static int pick(ObjectNode state, int seat, List<Integer> pool) {
    int best = -1;
    int bestScore = Integer.MIN_VALUE;
    for (int target : pool) {
      int value = score(state, seat, target);
      if (best < 0 || value > bestScore) {
        best = target;
        bestScore = value;
      }
    }
    return best;
  }

  private static String fallbackSpeech(String role, int target) {
    String targetText = target >= 0 ? (target + 1) + " 号" : "";
    if (WOLF.equals(role)) {
      return target >= 0
          ? "我只是个普通村民。" + targetText + " 的发言有点绕，我想听听他怎么解释。"
          : "我只是个普通村民，昨晚的信息太少，先听听大家的判断。";
    }
    if (SEER.equals(role)) {
      return target >= 0
          ? "我这边有一些信息，先看 " + targetText + " 怎么解释。"
          : "我有一些信息，但现在还不适合完全摊开。";
    }
    if (WITCH.equals(role)) {
      return target >= 0
          ? "昨晚的情况有些复杂，" + targetText + " 的发言让我在意。"
          : "昨晚的情况有些复杂，我先听听大家的判断。";
    }
    return target >= 0
        ? "我觉得 " + targetText + " 的发言需要多解释一下。"
        : "我先过一轮，听听大家的判断。";
  }

  private static String roleName(String role) {
    if (WOLF.equals(role)) {
      return "狼人";
    }
    if (SEER.equals(role)) {
      return "预言家";
    }
    if (WITCH.equals(role)) {
      return "女巫";
    }
    return "村民";
  }

  private static String teamOf(String role) {
    return WOLF.equals(role) ? WOLVES : VILLAGE;
  }

  private static int count(ObjectNode state) {
    require(state != null && TYPE.equals(state.path("type").asText()), "局面类型不匹配");
    JsonNode roles = state.path("private").path("roles");
    require(roles.isArray() && !roles.isEmpty(), "狼人杀私有状态缺失");
    return roles.size();
  }

  private static ObjectNode werewolf(ObjectNode state) {
    JsonNode node = state.path("werewolf");
    require(node.isObject(), "狼人杀内部状态缺失");
    return (ObjectNode) node;
  }

  private static ObjectNode secret(ObjectNode state) {
    JsonNode node = state.path("private");
    require(node.isObject(), "狼人杀私有状态缺失");
    return (ObjectNode) node;
  }

  private static ObjectNode night(ObjectNode state) {
    JsonNode node = secret(state).path("night");
    require(node.isObject(), "狼人杀夜间状态缺失");
    return (ObjectNode) node;
  }

  private static boolean alive(ObjectNode state, int seat) {
    return werewolf(state).path("alive").path(seat).asBoolean();
  }

  private static String role(ObjectNode state, int seat) {
    return secret(state).path("roles").path(seat).asText();
  }

  private static int suspicion(ObjectNode state, int seat) {
    return secret(state).path("suspicion").path(seat).asInt();
  }

  /** 阵营键：狼人属于 WOLVES，其余角色属于 VILLAGE；同阵营真人之间不转移积分。 */
  @Override
  public List<String> sides(ObjectNode state, int seats) {
    List<String> result = new ArrayList<>(seats);
    for (int seat = 0; seat < seats; seat++) {
      result.add(WOLF.equals(role(state, seat)) ? WOLVES : VILLAGE);
    }
    return result;
  }

  /**
   * 按阵营给结果：`winnerTeam` 存在时同阵营全员 WIN、另一阵营全员 LOSS。
   * 直接读 `winner` 会只让获胜阵营里编号最小的席位记胜，把同阵营真人误判为负。
   */
  @Override
  public Map<Integer, String> outcomes(ObjectNode state, int seats) {
    String team = state.path("winnerTeam").asText("");
    if (team.isBlank()) {
      team = werewolf(state).path("winnerTeam").asText("");
    }
    if (team.isBlank()) {
      return GameEngine.super.outcomes(state, seats);
    }
    Map<Integer, String> result = new LinkedHashMap<>();
    for (int seat = 0; seat < seats; seat++) {
      String own = WOLF.equals(role(state, seat)) ? WOLVES : VILLAGE;
      result.put(seat, team.equals(own) ? "WIN" : "LOSS");
    }
    return result;
  }
}
