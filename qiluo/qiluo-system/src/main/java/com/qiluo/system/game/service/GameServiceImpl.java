package com.qiluo.system.game.service;

import static com.qiluo.common.game.GameException.require;
import static com.qiluo.system.game.infrastructure.GameJson.node;
import static com.qiluo.system.game.infrastructure.GameJson.object;
import static com.qiluo.system.game.infrastructure.GameJson.read;

import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.qiluo.common.game.GameContracts.Agent;
import com.qiluo.common.game.GameContracts.Command;
import com.qiluo.common.game.GameContracts.CreateMatch;
import com.qiluo.common.game.GameContracts.Settings;
import com.qiluo.common.game.api.GameService;
import com.qiluo.system.game.domain.GameRows.Match;
import com.qiluo.system.game.domain.GameRows.Payload;
import com.qiluo.system.game.domain.GameRuleVersions;
import com.qiluo.system.game.engine.GameEngines;
import com.qiluo.system.game.mapper.GameMapper;
import java.security.SecureRandom;
import java.time.Clock;
import java.time.LocalDateTime;
import java.util.List;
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
  private final TransactionTemplate tx;
  private final Clock clock;
  private final SecureRandom random = new SecureRandom();

  public GameServiceImpl(GameMapper mapper, MatchStore store, GameModelServiceImpl models,
      AiJobService jobs, TransactionTemplate tx, Clock clock) {
    this.mapper = mapper;
    this.store = store;
    this.models = models;
    this.jobs = jobs;
    this.tx = tx;
    this.clock = clock;
  }

  @Override
  public List<ObjectNode> catalog() {
    return List.of(catalog("GOMOKU"), catalog("DOUDIZHU"), catalog("AEROPLANE"),
        catalog("MONOPOLY"), catalog("XIANGQI"), catalog("ADVENTURE"));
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
      default -> throw new IllegalArgumentException("不支持的游戏类型");
    }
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

  @Override
  public ObjectNode create(long owner, CreateMatch input) {
    Match existing = mapper.created(owner, input.commandId());
    if (existing != null) {
      boardOnly(existing);
      return store.view(existing, null);
    }
    validateSeats(owner, input.agents(), input.gameType().name());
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
        ObjectNode payload = object().put("humanSeat", human).put("mode", input.mode().name())
            .put("reasoningEffort", input.reasoningEffort() == null ? "" : input.reasoningEffort())
            .put("thinkingEnabled", input.thinkingEnabled()).put("configVersion", 0)
            .put("moveCount", 0);
        // 纯引擎只生成规则状态，固定发行版本从第一次持久化起由服务端写入。
        payload.set("state", GameEngines.get(row.gameType).initial(players, random.nextLong())
            .put("ruleVersion", GameRuleVersions.current(row.gameType)));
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
    return mapper.matches(owner).stream().map(row -> store.view(row, null)).toList();
  }

  @Override
  public ObjectNode match(long owner, String id) {
    Match row = store.owned(owner, id, false);
    return store.view(row, mapper.latestJob(id));
  }

  @Override
  public ObjectNode act(long owner, String id, Command input) {
    return tx.execute(status -> {
      Match row = store.owned(owner, id, true);
      boardOnly(row);
      if (mapper.command(id, input.commandId()) != null) {
        return store.view(row, null);
      }
      store.active(row, input.expectedVersion());
      require(store.humanTurn(row), 409, "当前不是玩家回合");
      require(!MatchStore.isActive(mapper.latestJob(id)), 409, "AI 任务仍在执行");
      store.apply(row, read(row.payload).path("humanSeat").asInt(), input.action().value(),
          input.commandId(), "HUMAN", null);
      return store.view(row, null);
    });
  }

  @Override
  public ObjectNode requestAi(long owner, String id, long version) {
    boardOnly(store.owned(owner, id, false));
    return jobs.request(owner, id, version);
  }

  @Override
  public ObjectNode settings(long owner, String id, Settings input) {
    boardOnly(store.owned(owner, id, false));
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
      Match row = store.owned(owner, id, true);
      boardOnly(row);
      if ("PLAYING".equals(row.status)) {
        row.status = "ABANDONED";
        ObjectNode payload = read(row.payload).put("result", "玩家已放弃");
        store.save(row, payload, "@abandon", null);
      }
      return store.view(row, null);
    });
  }

  @Override
  public ObjectNode replay(long owner, String id) {
    Match row = store.owned(owner, id, false);
    boardOnly(row);
    return store.replay(row);
  }

  /** 旧棋类写入/回放入口禁止跨类型复用冒险主键，包括重复开局命令。 */
  private static void boardOnly(Match row) {
    require(!"ADVENTURE".equals(row.gameType), 409, "请使用冒险专用接口");
  }
}
