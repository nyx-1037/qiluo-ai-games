package com.qiluo.system.game.service;

import static com.qiluo.common.game.GameException.require;
import static com.qiluo.system.game.infrastructure.GameJson.node;
import static com.qiluo.system.game.infrastructure.GameJson.object;
import static com.qiluo.system.game.infrastructure.GameJson.read;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.qiluo.common.game.GameContracts.Agent;
import com.qiluo.common.game.GameContracts.Autopilot;
import com.qiluo.common.game.GameException;
import com.qiluo.common.game.GameContracts.Command;
import com.qiluo.common.game.GameContracts.CreateMatch;
import com.qiluo.common.game.GameContracts.Settings;
import com.qiluo.common.game.api.GameService;
import com.qiluo.system.game.domain.GameRows.Job;
import com.qiluo.system.game.domain.GameRows.Match;
import com.qiluo.system.game.domain.GameRows.Payload;
import com.qiluo.system.game.domain.GameRuleVersions;
import com.qiluo.system.game.engine.GameEngines;
import com.qiluo.system.game.lobby.MatchBanCheck;
import com.qiluo.system.game.lobby.MatchExpiryService;
import com.qiluo.system.game.lobby.MatchPlayers;
import com.qiluo.system.game.lobby.MatchSettlement;
import com.qiluo.system.game.lobby.MatchSessionService;
import com.qiluo.system.game.lobby.MatchRules;
import com.qiluo.system.game.lobby.MultiplayerGames;
import com.qiluo.system.game.mapper.GameMapper;
import com.qiluo.system.game.mapper.MatchPlayerMapper;
import java.security.SecureRandom;
import java.time.Clock;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;

/** 对局应用服务，归属校验、幂等命令与版本提交统一在此编排。 */
@Service
public class GameServiceImpl implements GameService {
  private final GameMapper mapper;
  private final MatchStore store;
  private final GameModelServiceImpl models;
  private final AiJobService jobs;
  private final AiBillingService billing;
  private final MatchSettlement settlement;
  private final MatchExpiryService expiry;
  private final MatchSessionService sessions;
  private final MatchRules rules;
  private final MatchPlayerMapper players;
  private final MatchBanCheck bans;
  private final TransactionTemplate tx;
  private final Clock clock;
  private final SecureRandom random = new SecureRandom();
  /** 用户没有任何个人智能体时的托管兜底人设；不写入个人智能体列表。 */
  private static final ObjectNode BUILTIN_HOST = object().put("name", "七洛托管").put("avatar", "orbit")
      .put("personality", "稳健")
      .put("description", "代替玩家操作其席位，只使用该席位可见的信息与合法候选。")
      .put("difficulty", 3).putNull("textModelId").putNull("decisionModelId");

  public GameServiceImpl(GameMapper mapper, MatchStore store, GameModelServiceImpl models,
      AiJobService jobs, AiBillingService billing, MatchSettlement settlement,
      MatchExpiryService expiry, MatchSessionService sessions, MatchRules rules,
      MatchPlayerMapper players, MatchBanCheck bans, TransactionTemplate tx, Clock clock) {
    this.mapper = mapper;
    this.store = store;
    this.models = models;
    this.jobs = jobs;
    this.billing = billing;
    this.settlement = settlement;
    this.expiry = expiry;
    this.sessions = sessions;
    this.rules = rules;
    this.players = players;
    this.bans = bans;
    this.tx = tx;
    this.clock = clock;
  }

  @Override
  public List<ObjectNode> catalog() {
    return List.of(catalog("GOMOKU"), catalog("DOUDIZHU"), catalog("AEROPLANE"),
        catalog("MONOPOLY"), catalog("XIANGQI"), catalog("GO"), catalog("CHECKERS"),
        catalog("WEREWOLF"), catalog("ADVENTURE"));
  }

  @Override
  public ObjectNode catalog(String type) {
    if ("ADVENTURE".equals(type)) {
      ObjectNode entry = object().put("type", type).put("ruleVersion", GameRuleVersions.current(type))
          .put("name", "文字冒险").put("subtitle", "原创世界 · 单人叙事").put("players", "1 人")
          .put("duration", "短篇 1 章 / 标准 3 章").put("minAi", 0).put("maxAi", 0)
          .put("description", "探索四套原创剧本或审核后的自定义世界，规则裁决意图，模型创作叙事");
      entry.putArray("rules").add("独立叙事，无对手席位；资源、线索及结局由规则决定")
          .add("内置剧情无需模型；自定义世界和自由意图需要可用文本模型")
          .add("生成内容必须独立审核，调用与审核共享额度；失败关闭自由生成");
      entry.set("multiplayer", MultiplayerGames.catalogNode(type));
      return entry;
    }
    GameEngines.get(type);
    ObjectNode entry = object().put("type", type).put("ruleVersion", GameRuleVersions.current(type));
    switch (type) {
      case "GOMOKU" -> {
        entry.put("name", "五子棋").put("subtitle", "十五路自由规则").put("players", "1 人 + 1 AI")
            .put("duration", "约 5–15 分钟").put("minAi", 1).put("maxAi", 1)
            .put("description", "黑先白后，横竖斜线连续至少五子获胜");
        entry.putArray("rules").add("15×15 自由规则，无禁手、无交换开局")
            .add("同色连续至少五子获胜，满盘无胜为和棋").add("不提供悔棋");
      }
      case "DOUDIZHU" -> {
        entry.put("name", "斗地主").put("subtitle", "经典三人无癞子").put("players", "1 人 + 2 AI")
            .put("duration", "约 5–10 分钟").put("minAi", 2).put("maxAi", 2)
            .put("description", "轮流叫分，地主与两位农民分别争先出完");
        entry.putArray("rules").add("54 张牌，每人 17 张，底牌 3 张；全不叫重新发牌")
            .add("顺子不含 2 和王；飞机单翅可使用对子但不与主体重叠")
            .add("四带二单牌允许一对；炸弹、王炸及春天计倍，积分不关联金钱");
      }
      case "AEROPLANE" -> {
        entry.put("name", "飞行棋").put("subtitle", "七洛经典版").put("players", "1 人 + 1–3 AI")
            .put("duration", "约 10–25 分钟").put("minAi", 1).put("maxAi", 3)
            .put("description", "每方四架飞机，全部到达终点即获胜");
        entry.putArray("rules").add("掷出 6 可起飞并追加回合；连续第三个 6 作废并结束回合")
            .add("同色跳跃和固定捷径最多各一次，撞机只处理实际落点")
            .add("终点超出反弹，同阵营飞机逐架移动；骰子由服务端生成");
      }
      case "XIANGQI" -> {
        entry.put("name", "中国象棋").put("subtitle", "楚河汉界 · 经典对弈")
            .put("players", "1 人 + 1 AI").put("minAi", 1).put("maxAi", 1)
            .put("duration", "约 15–40 分钟")
            .put("description", "执子楚河汉界，以车马炮布局攻防，体验传统中国象棋");
        entry.putArray("rules").add("九路十横线、三十二枚棋子，红方先行；可选择执红或执黑")
            .add("马走日须无蹩腿，象走田不过河，炮隔一子吃子；将帅不得照面")
            .add("不能自陷将军，将死或困毙均判负；支持认输与完整棋谱回放")
            .add("服务端验证走棋；模型不可用时由本地搜索策略接管，不提供悔棋");
      }
      case "MONOPOLY" -> {
        entry.put("name", "大富翁").put("subtitle", "海湾大亨 · 经典地产桌游")
            .put("players", "1 人 + 1–3 AI").put("minAi", 1).put("maxAi", 3)
            .put("duration", "长局 · 可随时保存离开")
            .put("description", "经营四十格海湾城市，通过买地、拍卖、交易与建造成为最后的地产大亨");
        entry.putArray("rules").add("每人初始 1500 游戏币；双骰移动，经过出发港领取 200")
            .add("28 张地契、8 组街区，完整拍卖、双边交易、抵押与破产清算")
            .add("32 栋房屋与 12 座酒店，成套且均匀建拆，库存不足进入建筑竞拍")
            .add("机会与社区各 16 张卡；连续第三次双骰相同入狱，出狱费用 50")
            .add("数字版：固定税 200/100，停车无奖池，自动收租，管理窗口顺序经营")
            .add("竞拍每次至少增加 1 游戏币；退出本场不可重入，拒买者仍可参拍")
            .add("金额精确到 0.01 游戏币，转入抵押地产需付 10% 利息；游戏币无真实金钱价值")
            .add("真人淘汰后暂停，主动选择继续观战才继续 AI 决策；付费模型沿用当前额度");
      }
      case "GO" -> {
        entry.put("name", "围棋").put("subtitle", "一枰静气，落子有声")
            .put("players", "1 人 + 1 AI").put("duration", "约 10–60 分钟")
            .put("minAi", 1).put("maxAi", 1).put("defaultVariant", "9")
            .put("description", "9 / 13 / 19 路可选，支持提子、打劫、虚着、认输与终局数子；对手由本地棋力评估与模型共同决策");
        entry.putArray("rules").add("黑棋先行，双方轮流在交叉点落子；棋子落下后不再移动")
            .add("禁止自杀；单劫采用简单劫争规则，提劫后不能立即回提")
            .add("连续两次虚着进入终局，按活子加单色围空数子，白贴 6.5 目；本版不自动提死子")
            .add("可认输；终局展示领地归属、提子数与得分")
            .add("落点、提子、劫点与胜负均由服务端裁决；模型不可用时由本地策略接管");
        entry.putArray("variants")
            .add(object().put("value", "9").put("label", "9 路 · 快棋").put("description", "节奏紧凑，适合快速对局。"))
            .add(object().put("value", "13").put("label", "13 路 · 中盘").put("description", "兼顾布局与战斗，单局约 15–30 分钟。"))
            .add(object().put("value", "19").put("label", "19 路 · 标准").put("description", "完整标准棋盘，单局更长，建议全屏对局。"));
      }
      case "CHECKERS" -> {
        entry.put("name", "跳棋").put("subtitle", "星盘弹珠，或木盘连吃")
            .put("players", "1 人 + 1 AI").put("duration", "约 10–30 分钟")
            .put("minAi", 1).put("maxAi", 1).put("defaultVariant", "CN")
            .put("description", "中国跳棋与 8×8 国际跳棋双形态；支持连跳路径预览、强制吃子、升王与完整回放");
        entry.putArray("rules")
            .add("【中国跳棋】2 人对角开局，各 10 枚弹珠；可走一步或连续跳跃，先填满对方三角阵地者胜，400 手未分胜负判和")
            .add("【国际跳棋】8×8 深色格，双方各 12 子；普通子斜向前进、仅向前吃子，王棋可任意斜向移动与跳吃")
            .add("【国际跳棋】有吃子时必须吃，连吃须走到不能再吃；普通子到达底线升王并结束本回合；80 手无吃子或升王判和")
            .add("路径是否合法、吃子与胜负均由服务端裁决；模型不可用时由本地策略接管");
        entry.putArray("variants")
            .add(object().put("value", "CN").put("label", "中国跳棋 · 六角星盘").put("description", "2 人对角，弹珠先填满对方阵地者胜。"))
            .add(object().put("value", "INTL").put("label", "国际跳棋 · 8×8").put("description", "斜向走子、强制连吃、升王，传统木盘。"));
      }
      case "WEREWOLF" -> {
        entry.put("name", "AI 狼人杀").put("subtitle", "天黑请闭眼，听懂每一句发言")
            .put("players", "1 人 + 5–7 AI").put("duration", "约 15–30 分钟")
            .put("minAi", 5).put("maxAi", 7).put("defaultVariant", "6")
            .put("description", "6 / 8 人村庄局：狼人、预言家、女巫与村民在聊天窗口里发言、投票、放逐；夜间与投票由服务端裁决");
        entry.putArray("rules")
            .add("6 人局：2 狼人、1 预言家、1 女巫、2 村民；8 人局：3 狼人、1 预言家、1 女巫、3 村民；身份由服务端随机分配")
            .add("夜晚按狼人袭击 → 预言家查验 → 女巫用药三个子阶段依次进行，每个子阶段只有一名行动者")
            .add("白天按座位顺序轮流发言，随后每人投票；票高者放逐，平票无人出局")
            .add("狼人全部出局好人胜；存活狼人数不少于存活好人数时狼人胜")
            .add("玩家出局后默认暂停付费 AI 回合，确认继续观战后才继续；AI 发言正文来自已校验的文本模型摘要");
        entry.putArray("variants")
            .add(object().put("value", "6").put("label", "6 人局 · 2 狼人").put("description", "1 预言家、1 女巫、2 村民，节奏更快。"))
            .add(object().put("value", "8").put("label", "8 人局 · 3 狼人").put("description", "1 预言家、1 女巫、3 村民，推理更深。"));
      }
      default -> throw new IllegalArgumentException("不支持的游戏类型");
    }
    // 联机能力随目录下发：房间/匹配/排行/结算都读同一份静态元数据。
    entry.set("multiplayer", MultiplayerGames.catalogNode(type));
    return entry;
  }

  @Override
  public List<ObjectNode> agents(long owner) {
    return mapper.agents(owner).stream().map(row -> read(row.payload).put("id", row.id)).toList();
  }

  @Override
  public ObjectNode saveAgent(long owner, Agent input, boolean update) {
    require(update == (input.id() != null), 400, "智能体主键与操作不匹配");
    models.validateAgents(List.of(input));
    return tx.execute(status -> {
      require(mapper.lockOwner(owner) != null, 403, "用户不可用");
      Payload row = new Payload();
      row.id = input.id();
      row.userId = owner;
      ObjectNode payload = node(input);
      payload.remove("id");
      row.payload = payload.toString();
      if (update) {
        require(mapper.updateAgent(row) == 1, 404, "智能体不存在或无权访问");
      } else {
        // 固定用户锁确保并发创建也不能突破数量限制。
        require(mapper.agents(owner).size() < 100, 400, "个人智能体数量已达上限");
        require(mapper.insertAgent(row) == 1, 409, "智能体保存失败");
      }
      return payload.put("id", row.id);
    });
  }

  @Override
  public void deleteAgent(long owner, long id) {
    require(mapper.deleteAgent(owner, id) == 1, 404, "智能体不存在或无权访问");
  }

  private void validateSeats(long owner, List<Agent> agents, String type) {
    int count = agents.size();
    require(count >= catalog(type).path("minAi").asInt()
        && count <= catalog(type).path("maxAi").asInt(), 400, "AI 席位数量不符合游戏规则");
    Set<Long> owned = mapper.agents(owner).stream().map(row -> row.id).collect(Collectors.toSet());
    for (Agent agent : agents) {
      require(agent.id() == null || owned.contains(agent.id()), 404, "智能体不存在或无权访问");
    }
    models.validateAgents(agents);
  }

  /** 变体必须来自目录白名单；留空时使用目录默认变体，未声明变体的游戏不接受任何变体。 */
  private String resolveVariant(String type, String requested) {
    ObjectNode metadata = catalog(type);
    JsonNode variants = metadata.path("variants");
    String value = requested == null || requested.isBlank()
        ? metadata.path("defaultVariant").asText("") : requested;
    if (variants.isArray() && !variants.isEmpty()) {
      boolean known = false;
      for (JsonNode item : variants) {
        known |= item.path("value").asText().equals(value);
      }
      require(known, 400, "不支持的游戏变体");
    } else {
      require(value.isEmpty(), 400, "该游戏不支持变体");
    }
    return value;
  }

  @Override
  public ObjectNode create(long owner, CreateMatch input) {
    Match existing = mapper.created(owner, input.commandId());
    if (existing != null) {
      boardOnly(existing);
      return store.view(existing, null);
    }
    validateSeats(owner, input.agents(), input.gameType().name());
    String variant = resolveVariant(input.gameType().name(), input.variant());
    try {
      return tx.execute(status -> {
        Match row = new Match();
        row.id = UUID.randomUUID().toString();
        row.userId = owner;
        row.commandId = input.commandId();
        row.gameType = input.gameType().name();
        row.status = "PLAYING";
        row.createTime = LocalDateTime.now(clock);
        row.updateTime = row.createTime;
        int players = input.agents().size() + 1;
        int human = switch (input.firstPlayer()) {
          case HUMAN -> 0;
          case AI -> 1;
          case RANDOM -> random.nextInt(players);
        };
        ObjectNode payload = object().put("arena", "SOLO").put("variant", variant)
            .put("humanSeat", human).put("mode", input.mode().name())
            .put("reasoningEffort", input.reasoningEffort() == null ? "" : input.reasoningEffort())
            .put("thinkingEnabled", input.thinkingEnabled()).put("configVersion", 0)
            .put("moveCount", 0);
        // 纯引擎只生成规则状态，固定发行版本从第一次持久化起由服务端写入。
        ObjectNode initial;
        try {
          initial = GameEngines.get(row.gameType).initial(players, random.nextLong(), variant);
        } catch (IllegalArgumentException invalid) {
          // 引擎对人数与变体组合的裁决直接作为可读的开局错误返回。
          throw new GameException(400, invalid.getMessage());
        }
        payload.set("state", initial.put("ruleVersion", GameRuleVersions.current(row.gameType)));
        seats(payload, input.agents(), human);
        payload.putArray("moves");
        row.payload = payload.toString();
        require(mapper.insertMatch(row) == 1, 409, "对局保存失败");
        store.snapshot(row, "@initial", null);
        return store.view(row, null);
      });
    } catch (DuplicateKeyException duplicate) {
      Match created = mapper.created(owner, input.commandId());
      require(created != null, 409, "开局命令发生冲突");
      boardOnly(created);
      return store.view(created, null);
    }
  }

  private void seats(ObjectNode payload, List<Agent> agents, int human) {
    ArrayNode seats = payload.putArray("seats");
    ArrayNode snapshots = payload.putArray("agentsBySeat");
    int index = 0;
    for (int seat = 0; seat <= agents.size(); seat++) {
      if (seat == human) {
        seats.add(object().put("seat", seat).put("name", "玩家").put("human", true)
            .put("avatar", "human").put("personality", ""));
        snapshots.addNull();
      } else {
        Agent agent = agents.get(index++);
        seats.add(object().put("seat", seat).put("name", agent.name()).put("human", false)
            .put("avatar", agent.avatar()).put("personality", agent.personality()));
        snapshots.add(node(agent));
      }
    }
  }

  @Override
  public List<ObjectNode> matches(long owner) {
    List<ObjectNode> views = new ArrayList<>();
    for (Match row : mapper.matches(owner)) {
      Match current = row;
      // 惰性过期只处理带 arena 的进行中对局；旧存档行为不变。
      if ("PLAYING".equals(row.status) && expiry.isExpired(row)) {
        try {
          expiry.settle(row.id);
          Match fresh = mapper.match(owner, row.id);
          if (fresh != null) {
            current = fresh;
          }
        } catch (GameException ignored) {
          // 并发收尾已由另一路径完成；照常返回当前快照。
        }
      }
      views.add(store.view(current, store.seatOf(current, owner), null));
    }
    return views;
  }

  @Override
  public ObjectNode match(long owner, String id) {
    return tx.execute(status -> {
      Match row = store.lockedFor(owner, id);
      int seat = store.seatOf(row, owner);
      adjudicate(row, owner);
      expiry.settleIfExpired(row);
      // 多人局不创建 AI 任务，job 恒为 null。
      boolean multi = MatchPlayers.multi(read(row.payload));
      Job job = multi ? null : mapper.latestJob(id);
      return store.view(row, seat, job);
    });
  }

  @Override
  public ObjectNode act(long owner, String id, Command input) {
    return tx.execute(status -> {
      Match row = store.lockedFor(owner, id);
      boardOnly(row);
      int seat = store.seatOf(row, owner);
      if (MatchPlayers.multi(read(row.payload))) {
        adjudicate(row, owner);
        require("PLAYING".equals(row.status), 409, "对局已经结束");
        if (mapper.command(id, input.commandId()) != null) {
          return store.view(row, store.seatOf(row, owner), null);
        }
        store.active(row, input.expectedVersion());
        require(!MatchPlayers.systemSeats(read(row.payload)).contains(seat), 409, "当前席位由系统代管");
        require(store.state(row).path("turn").asInt() == seat, 409, "当前不是玩家回合");
        settlement.apply(row, seat, input.action().value(), "HUMAN", input.commandId(), null);
        return store.view(row, store.seatOf(row, owner), null);
      }
      if (mapper.command(id, input.commandId()) != null) {
        return store.view(row, null);
      }
      store.active(row, input.expectedVersion());
      require(store.humanTurn(row), 409, "当前不是玩家回合");
      require(!MatchStore.isActive(mapper.latestJob(id)), 409, "AI 任务仍在执行");
      settlement.apply(row, read(row.payload).path("humanSeat").asInt(), input.action().value(),
          "HUMAN", input.commandId(), null);
      return store.view(row, null);
    });
  }

  @Override
  public ObjectNode requestAi(long owner, String id, long version) {
    Match probe = store.readableFor(owner, id);
    boardOnly(probe);
    if (!MatchPlayers.multi(read(probe.payload))) {
      return jobs.request(owner, id, version);
    }
    return tx.execute(status -> aiTurn(owner, id, version));
  }

  /**
   * 多人局 `ai-turns`：由任一参与者请求，在行锁内把“本回合应自动执行”的席位用本地策略走一步。
   * 不创建 AI 任务、不调模型、不占额度；每回合只落地一次，服务端不在后台推进任何回合。
   *
   * <p>回合超时与三振只对“真人且在线、且未进入永久代管”的席位生效；AI 补位、系统代管与
   * ≥3 人局中离线超阈值的席位都不累计 strikes（离线即系统代管，不等回合时限）。
   */
  private ObjectNode aiTurn(long owner, String id, long version) {
    Match row = store.lockedFor(owner, id);
    adjudicate(row, owner);
    require("PLAYING".equals(row.status), 409, "对局已经结束");
    store.active(row, version);
    ObjectNode payload = read(row.payload);
    int turn = store.state(row).path("turn").asInt();
    boolean human = MatchPlayers.humanSeat(payload, turn);
    List<MatchPlayers.Human> humans = MatchPlayers.humans(payload);
    boolean permanent = MatchPlayers.systemSeats(payload).contains(turn);
    // “在场过期”与“离线即代管”分开：前者是所有真人席位的三振豁免，后者只在 ≥3 人局生效。
    boolean stale = human && !permanent && offlineNow(row, payload, turn);
    boolean offline = stale && humans.size() >= 3;
    int turnSeconds = rules.turnSeconds(row.gameType);
    boolean timeout = human && !permanent && !stale && turnSeconds > 0
        && row.updateTime.plusSeconds(turnSeconds).isBefore(LocalDateTime.now(clock));
    boolean automated = !human || permanent || offline || timeout;
    require(automated, 409, human ? "等待对手行动" : "当前不是系统回合");
    ObjectNode action = GameEngines.get(row.gameType).chooseLocal(store.state(row), turn,
        MatchPlayers.personality(payload, turn), MatchPlayers.LOCAL_DIFFICULTY);
    String source = !human ? "LOCAL" : timeout ? "TIMEOUT" : "SYSTEM";
    if (timeout) {
      int strikes = MatchPlayers.addTimeout(payload, turn);
      row.payload = payload.toString();
      if (strikes >= MatchPlayers.TIMEOUT_LIMIT) {
        if (humans.size() == 1) {
          // 1 人练习房没有对手：累计超时按单人规则结束为“超时未完成”，不构造 -1 席位结果。
          settlement.end(row, "ABANDONED", "IDLE_TIMEOUT",
              Map.of(turn, "UNFINISHED"), Map.of(turn, "IDLE_TIMEOUT"), Set.of());
          return store.view(row, store.seatOf(row, owner), null);
        }
        if (humans.size() == 2 && !hasHumanOpponent(row, payload, humans)) {
          // 同阵营二人局（斗地主双农民 vs AI 地主）没有真人对手：记未完成，不判负。
          Map<Integer, String> outcomes = new LinkedHashMap<>();
          Map<Integer, String> reasons = new LinkedHashMap<>();
          for (MatchPlayers.Human item : humans) {
            outcomes.put(item.seat(), "UNFINISHED");
            reasons.put(item.seat(), item.seat() == turn ? "TIMEOUT_LEFT" : "OPPONENT_LEFT");
          }
          settlement.end(row, "FINISHED", "NO_HUMAN_OPPONENT", outcomes, reasons, Set.of(turn));
          return store.view(row, store.seatOf(row, owner), null);
        }
        if (humans.size() <= 2) {
          // 2 人局第 3 次超时视同离开：立即判负结束，不再落地本回合。
          long rival = otherUserId(humans, turn);
          int rivalSeat = seatOfUser(humans, rival);
          Map<Integer, String> outcomes = new LinkedHashMap<>();
          outcomes.put(turn, "LOSS");
          outcomes.put(rivalSeat, "WIN");
          Map<Integer, String> reasons = new LinkedHashMap<>();
          reasons.put(turn, "TIMEOUT_LEFT");
          reasons.put(rivalSeat, "OPPONENT_LEFT");
          settlement.end(row, "FINISHED", "TIMEOUT_LEFT", outcomes, reasons, Set.of(turn));
          return store.view(row, store.seatOf(row, owner), null);
        }
        // ≥3 人局：转永久系统代管到终局，即使玩家在线也不再恢复手动。
        MatchPlayers.addSystemSeat(payload, turn);
        row.payload = payload.toString();
      }
    }
    settlement.apply(row, turn, action, source, "turn:" + row.version + ":" + turn, null);
    return store.view(row, store.seatOf(row, owner), null);
  }

  /** 当前席位是否为“真人且在场已过期”；缓存丢失或从未记录一律按在线处理。 */
  private boolean offlineNow(Match row, ObjectNode payload, int seat) {
    for (MatchPlayers.Human human : MatchPlayers.humans(payload)) {
      if (human.seat() != seat) {
        continue;
      }
      MatchSessionService.Presence seen = sessions.presence(row.id).get(human.userId());
      return seen != null && clock.millis() - seen.seenAt() > rules.offlineSeconds() * 1000L;
    }
    return false;
  }

  /** 这批真人之间是否存在跨阵营对；同阵营二人局返回 false（无真人对手）。 */
  private boolean hasHumanOpponent(Match row, ObjectNode payload, List<MatchPlayers.Human> humans) {
    List<String> sides = GameEngines.get(row.gameType)
        .sides(store.state(row), payload.path("seats").size());
    for (int i = 0; i < humans.size(); i++) {
      for (int j = i + 1; j < humans.size(); j++) {
        String left = sides.get(humans.get(i).seat());
        String right = sides.get(humans.get(j).seat());
        if (left != null && !left.equals(right)) {
          return true;
        }
      }
    }
    return false;
  }

  /** 托管开关版本中性：不递增 version、不写回放事件，因此不作废在途的对手任务。 */
  @Override
  public ObjectNode autopilot(long owner, String id, Autopilot input) {
    Match probe = store.readableFor(owner, id);
    boardOnly(probe);
    require(!"MULTI".equals(MatchStore.arena(probe)), 409, "多人对局不支持 AI 托管");
    return tx.execute(status -> {
      // 关闭托管会取消在途托管任务并退还预留，必须沿用 owner → 账本 → 对局 → 任务的锁序。
      billing.lockOwner(owner);
      Job latest = mapper.latestJob(id);
      boolean running = MatchStore.isActive(latest) && MatchStore.hosted(latest);
      if (!input.enabled() && running && read(latest.payload).path("remainingCalls").asLong() > 0) {
        billing.lock(owner, LocalDate.parse(read(latest.payload).path("usageDate").asText()));
      }
      Match row = store.owned(owner, id, true);
      boardOnly(row);
      store.active(row, input.expectedVersion());
      ObjectNode payload = read(row.payload);
      JsonNode current = payload.path("autopilot");
      JsonNode previous = current.path("agent");
      boolean enabled = current.path("enabled").asBoolean();
      if (input.enabled()) {
        // 每回合每席位只有一条任务：被接管取消的托管回合必须由玩家手动完成。
        require(enabled || !cancelledHere(latest, row.version), 409,
            "本回合托管任务已取消，请手动完成本回合后再开启托管");
        JsonNode agent = hostAgent(owner, input.agentId(), previous);
        boolean unchanged = enabled
            && agent.path("id").asLong(-1) == previous.path("id").asLong(-1);
        if (!unchanged) {
          require(!running, 409, "请等待当前托管操作完成后再更换代打智能体");
          payload.set("autopilot", object().put("enabled", true).set("agent", agent.deepCopy()));
          payload.put("configVersion", payload.path("configVersion").asLong() + 1);
          store.touch(row, payload);
        }
      } else if (enabled) {
        if (running) {
          jobs.cancelLocked(mapper.lockJob(latest.id), "已关闭 AI 托管，当前托管任务取消");
        }
        ((ObjectNode) current).put("enabled", false);
        store.touch(row, payload);
      }
      return store.view(row, mapper.latestJob(id));
    });
  }

  /** 代打智能体在开启时快照进对局，之后的编辑或删除不影响进行中的对局。 */
  private JsonNode hostAgent(long owner, Long id, JsonNode previous) {
    if (id == null && previous.isObject()) {
      return previous;
    }
    List<Payload> owned = mapper.agents(owner);
    Payload agent = id == null ? owned.isEmpty() ? null : owned.get(0)
        : owned.stream().filter(item -> id.equals(item.id)).findFirst()
            .orElseThrow(() -> new GameException(404, "智能体不存在或无权访问"));
    return agent == null ? BUILTIN_HOST.deepCopy() : read(agent.payload).put("id", agent.id);
  }

  /** 被接管取消的托管任务仍占用本回合的任务槽（uk_job_turn），同一回合不能再次托管。 */
  private static boolean cancelledHere(Job latest, long version) {
    return latest != null && latest.version == version
        && "CANCELLED".equals(latest.phase) && MatchStore.hosted(latest);
  }

  @Override
  public ObjectNode settings(long owner, String id, Settings input) {
    Match probe = store.readableFor(owner, id);
    boardOnly(probe);
    require(!"MULTI".equals(MatchStore.arena(probe)), 409, "多人对局不支持回合设置");
    if (input.agents() != null) {
      validateSeats(owner, input.agents(), store.owned(owner, id, false).gameType);
    }
    return tx.execute(status -> {
      Match row = store.owned(owner, id, true);
      boardOnly(row);
      if (mapper.command(id, input.commandId()) != null) {
        return store.view(row, null);
      }
      store.active(row, input.expectedVersion());
      require(!MatchStore.isActive(mapper.latestJob(id)), 409, "在途任务结束后才能修改配置");
      require(GameEngines.get(row.gameType).canConfigure(store.state(row)),
          409, "请先完成当前移动、拍卖、交易或债务结算");
      ObjectNode payload = read(row.payload);
      payload.put("mode", input.mode().name())
          .put("reasoningEffort", input.reasoningEffort() == null ? "" : input.reasoningEffort())
          .put("thinkingEnabled", input.thinkingEnabled())
          .put("configVersion", payload.path("configVersion").asLong() + 1);
      if (input.agents() != null) {
        require(input.agents().size() + 1 == payload.path("seats").size(), 400, "不能改变对局人数");
        seats(payload, input.agents(), payload.path("humanSeat").asInt());
      }
      store.save(row, payload, input.commandId(), null);
      return store.view(row, null);
    });
  }

  @Override
  public ObjectNode abandon(long owner, String id) {
    return tx.execute(status -> {
      Match row = store.lockedFor(owner, id);
      boardOnly(row);
      int seat = store.seatOf(row, owner);
      if (MatchPlayers.multi(read(row.payload))) {
        if ("PLAYING".equals(row.status)) {
          ObjectNode payload = read(row.payload);
          List<MatchPlayers.Human> humans = MatchPlayers.humans(payload);
          if (humans.size() < 2) {
            // 1 人 + AI 补位 = 单人练习：退出按单人规则记“已放弃 · 未完成”，不构造 -1 席位结果。
            settlement.end(row, "ABANDONED", "ABANDONED",
                Map.of(seat, "UNFINISHED"), Map.of(seat, "ABANDONED"), Set.of());
          } else if (humans.size() == 2 && !hasHumanOpponent(row, payload, humans)) {
            // 同阵营二人局（斗地主双农民）没有真人对手：记未完成，不判负。
            Map<Integer, String> outcomes = new LinkedHashMap<>();
            Map<Integer, String> reasons = new LinkedHashMap<>();
            for (MatchPlayers.Human item : humans) {
              outcomes.put(item.seat(), "UNFINISHED");
              reasons.put(item.seat(), item.seat() == seat ? "SELF_LEFT" : "OPPONENT_LEFT");
            }
            settlement.end(row, "FINISHED", "NO_HUMAN_OPPONENT", outcomes, reasons, Set.of(seat));
          } else if (humans.size() <= 2) {
            // 2 名真人：退出即判负结束（离开方负、留守方胜）。
            long rival = otherUserId(humans, seat);
            int rivalSeat = seatOfUser(humans, rival);
            Map<Integer, String> outcomes = new LinkedHashMap<>();
            outcomes.put(seat, "LOSS");
            outcomes.put(rivalSeat, "WIN");
            Map<Integer, String> reasons = new LinkedHashMap<>();
            reasons.put(seat, "SELF_LEFT");
            reasons.put(rivalSeat, "OPPONENT_LEFT");
            settlement.end(row, "FINISHED", "SELF_LEFT", outcomes, reasons, Set.of(seat));
          } else {
            // ≥3 名真人：席位转永久系统代管，对局继续；离场标记立即落到参与者行。
            MatchPlayers.addSystemSeat(payload, seat);
            players.markLeftEarly(row.id, owner);
            store.touch(row, payload);
          }
        }
        return store.view(row, store.seatOf(row, owner), null);
      }
      if ("PLAYING".equals(row.status)) {
        settlement.end(row, "ABANDONED", "ABANDONED",
            Map.of(seat, "UNFINISHED"), Map.of(seat, "ABANDONED"), Set.of());
      }
      return store.view(row, null);
    });
  }

  @Override
  public ObjectNode replay(long owner, String id) {
    Match row = store.readableFor(owner, id);
    boardOnly(row);
    return store.replay(row, store.seatOf(row, owner));
  }

  /**
   * 掉线裁决（仅多人）：先刷新请求者自己的在场，再看别人。2 人局对方离线超阈值即判负结束；
   * 双方都超时则作废不计分；≥3 人局只更新“系统代管”投影，对局继续。
   */
  private void adjudicate(Match row, long requester) {
    if (!MatchPlayers.multi(read(row.payload))) {
      return;
    }
    // 先读旧值识别“我也在超时后才回来”，再刷新自己，避免刚回来的请求者被判离线。
    MatchSessionService.Presence before = sessions.presence(row.id).get(requester);
    sessions.touch(row.id, requester, false);
    if (!"PLAYING".equals(row.status)) {
      return;
    }
    ObjectNode payload = read(row.payload);
    List<MatchPlayers.Human> humans = MatchPlayers.humans(payload);
    if (humans.size() < 2) {
      return;
    }
    Map<Long, MatchSessionService.Presence> presence = sessions.presence(row.id);
    if (presence.isEmpty()) {
      // 缓存丢失按“全部在线”处理，绝不误判代管或判负。
      return;
    }
    long now = clock.millis();
    long offlineMillis = rules.offlineSeconds() * 1000L;
    boolean meLate = before != null && now - before.seenAt() > offlineMillis;
    if (humans.size() == 2) {
      MatchPlayers.Human rival = humans.get(0).userId() == requester ? humans.get(1) : humans.get(0);
      // SEC-02：封禁期间心跳在 Controller 之前被拒绝，不能据此判负；视作“在场未知”继续等待。
      if (bans.banned(rival.userId())) {
        return;
      }
      MatchSessionService.Presence seen = presence.get(rival.userId());
      boolean rivalLate = seen != null && now - seen.seenAt() > offlineMillis;
      if (!rivalLate) {
        return;
      }
      int rivalSeat = rival.seat();
      int mySeat = seatOfUser(humans, requester);
      if (meLate) {
        // 谁的网络先恢复谁赢是不公平的；双方都超时即中止作废。
        Map<Integer, String> outcomes = new LinkedHashMap<>();
        Map<Integer, String> reasons = new LinkedHashMap<>();
        for (MatchPlayers.Human human : humans) {
          outcomes.put(human.seat(), "UNFINISHED");
          reasons.put(human.seat(), "MUTUAL_OFFLINE");
        }
        settlement.end(row, "FINISHED", "MUTUAL_OFFLINE", outcomes, reasons, Set.of());
      } else if (!hasHumanOpponent(row, payload, humans)) {
        // 同阵营二人局没有真人对手：一方离线只记未完成，不判负（v3.1 斗地主双农民口径）。
        Map<Integer, String> outcomes = new LinkedHashMap<>();
        Map<Integer, String> reasons = new LinkedHashMap<>();
        for (MatchPlayers.Human human : humans) {
          outcomes.put(human.seat(), "UNFINISHED");
          reasons.put(human.seat(), human.seat() == rivalSeat ? "OFFLINE_LOSS" : "OPPONENT_LEFT");
        }
        settlement.end(row, "FINISHED", "NO_HUMAN_OPPONENT", outcomes, reasons,
            Set.of(rivalSeat));
      } else {
        Map<Integer, String> outcomes = new LinkedHashMap<>();
        Map<Integer, String> reasons = new LinkedHashMap<>();
        outcomes.put(mySeat, "WIN");
        outcomes.put(rivalSeat, "LOSS");
        reasons.put(mySeat, "OPPONENT_LEFT");
        reasons.put(rivalSeat, "OFFLINE_LOSS");
        settlement.end(row, "FINISHED", "OFFLINE_LOSS", outcomes, reasons, Set.of(rivalSeat));
      }
    }
    // ≥3 人局只更新“系统代管”投影（由 MatchStore.view 计算），对局继续；
    // 全员离线作废只由 MatchExpiryService.allOffline 在 10 分钟阈值后触发，这里无可达分支。
  }

  private static long otherUserId(List<MatchPlayers.Human> humans, int seat) {
    for (MatchPlayers.Human human : humans) {
      if (human.seat() != seat) {
        return human.userId();
      }
    }
    return -1;
  }

  private static long otherUserId(List<MatchPlayers.Human> humans, long userId) {
    for (MatchPlayers.Human human : humans) {
      if (human.userId() != userId) {
        return human.userId();
      }
    }
    return -1;
  }

  private static int seatOfUser(List<MatchPlayers.Human> humans, long userId) {
    for (MatchPlayers.Human human : humans) {
      if (human.userId() == userId) {
        return human.seat();
      }
    }
    return -1;
  }

  /** 旧棋类写入/回放入口禁止跨类型复用冒险主键，包括重复开局命令。 */
  private static void boardOnly(Match row) {
    require(!"ADVENTURE".equals(row.gameType), 409, "请使用冒险专用接口");
  }
}
