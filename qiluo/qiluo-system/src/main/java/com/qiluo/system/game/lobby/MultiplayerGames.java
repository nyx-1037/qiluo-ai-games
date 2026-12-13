package com.qiluo.system.game.lobby;

import static com.qiluo.common.game.GameException.require;

import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.JsonNodeFactory;
import com.fasterxml.jackson.databind.node.ObjectNode;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 多人联机能力的唯一事实源：纯静态元数据注册表，只用 JDK 与 Jackson，不依赖 Spring、数据库或时钟。
 *
 * <p>房间、匹配、排行榜、结算与目录都读同一份数据；新增游戏只需实现引擎、注册
 * {@code GameEngines}、在此加一行，联机与排行能力自动获得，并由 {@code MultiplayerGamesTest}
 * 与目录交叉核对（变体取值必须与 {@code GameServiceImpl.catalog} 完全一致）。
 *
 * <p>字段口径：
 * <ul>
 *   <li>{@code available}：能否创建房间与入队；不开放时 {@code reason} 是玩家术语，必须原样展示。</li>
 *   <li>{@code players}：合法桌面人数，升序；空表示不支持联机。</li>
 *   <li>{@code variants}：合法变体取值；{@code players > 0} 的变体与人数一一对应（狼人杀）。</li>
 *   <li>{@code turnSeconds}：回合时限覆盖；{@code null} 表示用 {@code sys.game.match.turnSeconds}。</li>
 *   <li>{@code rated}：该游戏的多人对局是否计入天梯积分（还需要 2 名跨阵营真人）。</li>
 *   <li>{@code ranked}：该游戏是否设排行榜页签（文字冒险不设）。</li>
 * </ul>
 */
public final class MultiplayerGames {
  private MultiplayerGames() {}

  /** 狼人杀在修复夜间公共投影前不开放联机；目录与大厅共用这一句原因。 */
  public static final String WEREWOLF_REASON = "联机修复中";
  /** 文字冒险不设联机与排行榜；排行榜页脚与目录共用这一句原因。 */
  public static final String ADVENTURE_REASON = "文字冒险为单人叙事，不设联机与排行榜";
  /** 长考棋类与长局桌游的回合时限覆盖（秒）；其余游戏回落全局配置。 */
  public static final int LONG_TURN_SECONDS = 300;

  /** 变体；{@code players > 0} 表示选择该变体即固定桌面人数。 */
  public record Variant(String value, int players) {}

  /** 一款游戏的联机能力。所有集合不可变。 */
  public record GameMeta(
      String type,
      boolean available,
      String reason,
      List<Integer> players,
      List<Variant> variants,
      String defaultVariant,
      Integer turnSeconds,
      boolean rated,
      boolean ranked) {

    public GameMeta {
      players = List.copyOf(players);
      variants = List.copyOf(variants);
    }

    public int minPlayers() {
      return players.get(0);
    }

    public int maxPlayers() {
      return players.get(players.size() - 1);
    }

    public boolean hasVariants() {
      return !variants.isEmpty();
    }

    /** 该人数对应的唯一变体；没有绑定关系时返回 null。 */
    public String variantForPlayers(int count) {
      for (Variant variant : variants) {
        if (variant.players() == count) {
          return variant.value();
        }
      }
      return null;
    }

    /** 变体固定的人数；与人数无关时返回 null。 */
    public Integer playersForVariant(String variant) {
      for (Variant item : variants) {
        if (item.value().equals(variant)) {
          return item.players() > 0 ? item.players() : null;
        }
      }
      return null;
    }

    private boolean hasVariant(String variant) {
      for (Variant item : variants) {
        if (item.value().equals(variant)) {
          return true;
        }
      }
      return false;
    }
  }

  /** 校验并补全后的开桌参数：人数取默认值、变体取默认值并互相校对。 */
  public record Selection(GameMeta game, int players, String variant) {}

  private static final Map<String, GameMeta> REGISTRY = registry();

  /** 按类型取元数据；未知类型抛 IllegalArgumentException，与 {@code GameEngines.get} 一致。 */
  public static GameMeta of(String type) {
    GameMeta game = type == null ? null : REGISTRY.get(type);
    if (game == null) {
      throw new IllegalArgumentException("不支持的游戏类型");
    }
    return game;
  }

  /** 取“已开放联机”的元数据；未开放返回 400 与玩家术语原因（狼人杀不返回 500）。 */
  public static GameMeta openOrFail(String type) {
    GameMeta game = of(type);
    require(game.available(), 400, "该游戏暂不开放联机：" + game.reason());
    return game;
  }

  /** 全部游戏元数据，顺序与目录一致（含文字冒险与未开放多人的狼人杀）。 */
  public static List<GameMeta> all() {
    return List.copyOf(REGISTRY.values());
  }

  /** 开放多人的游戏，顺序与目录一致；大厅频道与排行榜页签都由它过滤生成。 */
  public static List<GameMeta> open() {
    return REGISTRY.values().stream().filter(GameMeta::available).toList();
  }

  /** 该游戏是否设排行榜；未知类型返回 false，不抛异常（目录渲染容错）。 */
  public static boolean ranked(String type) {
    GameMeta game = type == null ? null : REGISTRY.get(type);
    return game != null && game.ranked();
  }

  /** 该游戏的多人对局是否计天梯分；未知类型返回 false。 */
  public static boolean rated(String type) {
    GameMeta game = type == null ? null : REGISTRY.get(type);
    return game != null && game.available() && game.rated();
  }

  /** 回合时限覆盖；{@code null} 表示使用全局配置，未知类型同样返回 null。 */
  public static Integer turnSeconds(String type) {
    GameMeta game = type == null ? null : REGISTRY.get(type);
    return game == null ? null : game.turnSeconds();
  }

  /**
   * 校验人数与变体组合并补齐默认值。
   *
   * <p>规则：人数为空取该游戏最大合法人数（前端必须显式提交用户选择，默认值只兜底）；
   * 有变体且为空取 {@code defaultVariant}；变体固定人数时以变体为准，但显式给出的人数必须一致。
   *
   * @throws com.qiluo.common.game.GameException 400 游戏未开放、人数不合法、变体不合法或与人数矛盾
   */
  public static Selection select(String type, Integer players, String variant) {
    GameMeta game = openOrFail(type);
    int count = players == null ? game.maxPlayers() : players;
    require(game.players().contains(count), 400, "该游戏不支持 " + count + " 人联机");
    String value = variant == null || variant.isBlank()
        ? (game.hasVariants() ? game.defaultVariant() : "") : variant;
    if (game.hasVariants()) {
      require(game.hasVariant(value), 400, "不支持的游戏变体");
    } else {
      require(value.isEmpty(), 400, "该游戏不支持变体");
    }
    Integer bound = game.playersForVariant(value);
    if (bound != null) {
      require(players == null || bound == count, 400, "该游戏变体与人数不一致");
      count = bound;
    }
    return new Selection(game, count, value);
  }

  /**
   * 目录项里的 {@code multiplayer} 对象，供 {@code GET /game/catalog[/{type}]} 直接下发。
   *
   * <p>字段固定为 {@code available/reason/players/variants/defaultVariant/variantPlayers/
   * turnSeconds/rated/ranked}：{@code turnSeconds} 允许为 null（前端按“未覆盖”处理），
   * {@code variantPlayers} 恒为对象（无绑定关系时为空对象），避免前端做 undefined 判断。
   * 变体标签复用目录自身的 {@code variants[].label}，此处只给取值，避免两份文案漂移。
   */
  public static ObjectNode catalogNode(String type) {
    GameMeta game = of(type);
    ObjectNode node = JsonNodeFactory.instance.objectNode();
    node.put("available", game.available());
    node.put("reason", game.reason());
    ArrayNode counts = node.putArray("players");
    game.players().forEach(counts::add);
    ArrayNode values = node.putArray("variants");
    game.variants().forEach(variant -> values.add(variant.value()));
    node.put("defaultVariant", game.defaultVariant());
    ObjectNode bound = node.putObject("variantPlayers");
    for (Variant variant : game.variants()) {
      if (variant.players() > 0) {
        bound.put(variant.value(), variant.players());
      }
    }
    if (game.turnSeconds() == null) {
      node.putNull("turnSeconds");
    } else {
      node.put("turnSeconds", game.turnSeconds());
    }
    node.put("rated", game.rated());
    node.put("ranked", game.ranked());
    return node;
  }

  private static Map<String, GameMeta> registry() {
    Map<String, GameMeta> games = new LinkedHashMap<>();
    games.put("GOMOKU", new GameMeta("GOMOKU", true, "", List.of(2),
        List.of(), "", null, true, true));
    games.put("DOUDIZHU", new GameMeta("DOUDIZHU", true, "", List.of(3),
        List.of(), "", null, true, true));
    games.put("AEROPLANE", new GameMeta("AEROPLANE", true, "", List.of(2, 3, 4),
        List.of(), "", null, true, true));
    games.put("MONOPOLY", new GameMeta("MONOPOLY", true, "", List.of(2, 3, 4),
        List.of(), "", LONG_TURN_SECONDS, true, true));
    games.put("XIANGQI", new GameMeta("XIANGQI", true, "", List.of(2),
        List.of(), "", LONG_TURN_SECONDS, true, true));
    games.put("GO", new GameMeta("GO", true, "", List.of(2),
        List.of(new Variant("9", 0), new Variant("13", 0), new Variant("19", 0)),
        "9", LONG_TURN_SECONDS, true, true));
    games.put("CHECKERS", new GameMeta("CHECKERS", true, "", List.of(2),
        List.of(new Variant("CN", 0), new Variant("INTL", 0)), "CN", null, true, true));
    // 狼人杀人数与变体一一对应；开放条件见 reports/01 的 US-18（夜间投影修复）。
    games.put("WEREWOLF", new GameMeta("WEREWOLF", false, WEREWOLF_REASON, List.of(6, 8),
        List.of(new Variant("6", 6), new Variant("8", 8)), "6", null, false, true));
    games.put("ADVENTURE", new GameMeta("ADVENTURE", false, ADVENTURE_REASON, List.of(),
        List.of(), "", null, false, false));
    return java.util.Collections.unmodifiableMap(games);
  }
}
