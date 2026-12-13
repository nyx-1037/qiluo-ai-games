package com.qiluo.common.game;

import com.fasterxml.jackson.annotation.JsonAnySetter;
import com.fasterxml.jackson.core.JsonParser;
import com.fasterxml.jackson.databind.DeserializationContext;
import com.fasterxml.jackson.databind.JsonDeserializer;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.annotation.JsonDeserialize;
import com.fasterxml.jackson.databind.node.ObjectNode;
import jakarta.validation.Valid;
import jakarta.validation.constraints.DecimalMax;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.PositiveOrZero;
import jakarta.validation.constraints.Size;
import java.io.IOException;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/** 与前端定稿契约对齐的输入 DTO；身份只能来自认证上下文。 */
public final class GameContracts {
  private GameContracts() {}

  public enum GameType { GOMOKU, DOUDIZHU, AEROPLANE, MONOPOLY, XIANGQI, GO, CHECKERS, WEREWOLF }
  public enum Mode { HYBRID, TEXT_ONLY, DECISION_ONLY }
  public enum FirstPlayer { HUMAN, AI, RANDOM }

  /** 固定连通性测试只允许空请求，不能夹带自定义提示词。 */
  public record Empty() {}

  public record Agent(
      @Positive Long id,
      @NotBlank @Size(max = 40) String name,
      @NotBlank @Pattern(regexp = "[a-zA-Z0-9_-]{1,40}") String avatar,
      @NotBlank @Size(max = 40) String personality,
      @Size(max = 500) String description,
      @Min(1) @Max(5) int difficulty,
      @Positive Long textModelId,
      @Positive Long decisionModelId) {}

  public record CreateMatch(
      @NotBlank @Pattern(regexp = "[a-zA-Z0-9_-]{1,64}") String commandId,
      @NotNull GameType gameType,
      @NotNull @Size(min = 1, max = 7) List<@NotNull @Valid Agent> agents,
      @NotNull Mode mode,
      @NotNull FirstPlayer firstPlayer,
      @Pattern(regexp = "|none|minimal|low|medium|high") String reasoningEffort,
      boolean thinkingEnabled,
      /** 目录声明的变体编号；空值表示使用目录默认变体，具体白名单由服务端目录校验。 */
      @Pattern(regexp = "[a-zA-Z0-9_-]{0,16}") String variant) {}

  public record Command(
      @NotBlank @Pattern(regexp = "[a-zA-Z0-9_-]{1,64}") String commandId,
      @NotNull @PositiveOrZero Long expectedVersion,
      @NotNull @Valid Action action) {}

  public record Turn(@NotNull @PositiveOrZero Long expectedVersion) {}

  /** 托管开关以版本守卫且天然幂等：同状态重复提交不重复写入，因此不需要命令编号。 */
  public record Autopilot(
      @NotNull @PositiveOrZero Long expectedVersion,
      boolean enabled,
      @Positive Long agentId) {}

  public record Settings(
      @NotBlank @Pattern(regexp = "[a-zA-Z0-9_-]{1,64}") String commandId,
      @NotNull @PositiveOrZero Long expectedVersion,
      @NotNull Mode mode,
      @Pattern(regexp = "|none|minimal|low|medium|high") String reasoningEffort,
      boolean thinkingEnabled,
      @Size(min = 1, max = 7) List<@NotNull @Valid Agent> agents) {}

  /** 严格检查动作形状，不接受骰子、行动者身份、胜负或隐式字符串转数字。 */
  @JsonDeserialize(using = ActionReader.class)
  public record Action(ObjectNode value) {
    public Action {
      if (value == null || !value.path("type").isTextual()) {
        throw new IllegalArgumentException("动作类型无效");
      }
      String type = value.path("type").asText();
      Set<String> required = switch (type) {
        case "PLACE", "GO_PLACE" -> Set.of("type", "row", "col");
        case "BID" -> Set.of("type", "score");
        case "PLAY" -> Set.of("type", "cards");
        case "MOVE" -> Set.of("type", "piece");
        case "XIANGQI_MOVE" -> Set.of("type", "fromRow", "fromCol", "toRow", "toCol");
        case "XIANGQI_RESIGN", "PASS", "ROLL", "ESTATE_ROLL", "BUY_PROPERTY", "DECLINE_PURCHASE",
            "AUCTION_WITHDRAW", "FINISH_BUILD_REQUESTS", "FINISH_MANAGEMENT", "PAY_JAIL",
            "DECLARE_BANKRUPTCY", "ACCEPT_TRADE", "REJECT_TRADE", "GO_PASS", "GO_RESIGN",
            "WEREWOLF_NIGHT", "WEREWOLF_SPEAK" -> Set.of("type");
        case "AUCTION_BID" -> Set.of("type", "amount");
        case "REQUEST_BUILD", "SELL_BUILDING", "SELL_GROUP", "MORTGAGE", "REDEEM" ->
            Set.of("type", "propertyId");
        case "TRANSFER_MORTGAGE_CHOICE" -> Set.of("type", "propertyId", "redeem");
        case "USE_JAIL_CARD" -> Set.of("type", "cardId");
        case "PROPOSE_TRADE", "COUNTER_TRADE" -> Set.of("type", "targetSeat", "giveCash",
            "receiveCash", "giveProperties", "receiveProperties", "giveCards", "receiveCards",
            "redeemProperties");
        case "CHECKERS_MOVE" -> Set.of("type", "path");
        case "WEREWOLF_VOTE" -> Set.of("type", "targetSeat");
        default -> throw new IllegalArgumentException("动作类型无效");
      };
      // 狼人杀夜间与发言按角色可选携带目标、药水与发言正文；其余动作仍要求字段精确匹配。
      Set<String> optional = switch (type) {
        case "WEREWOLF_NIGHT" -> Set.of("targetSeat", "save", "poisonTarget");
        case "WEREWOLF_SPEAK" -> Set.of("targetSeat", "message");
        default -> Set.of();
      };
      Set<String> actual = new HashSet<>();
      value.fieldNames().forEachRemaining(actual::add);
      if (!actual.containsAll(required) || !actual.stream()
          .allMatch(field -> required.contains(field) || optional.contains(field))) {
        throw new IllegalArgumentException("动作字段不匹配");
      }
      for (String field : actual) {
        JsonNode entry = value.get(field);
        switch (field) {
          case "type", "cards" -> { }
          case "redeem" -> {
            if (!entry.isBoolean()) {
              throw new IllegalArgumentException("赎回选择必须为布尔值");
            }
          }
          case "save" -> {
            if (!entry.isBoolean()) {
              throw new IllegalArgumentException("解药选择必须为布尔值");
            }
          }
          case "cardId" -> jailCard(entry);
          case "giveProperties", "receiveProperties", "redeemProperties" -> properties(entry);
          case "giveCards", "receiveCards" -> jailCards(entry);
          case "path" -> path(entry);
          case "message" -> message(entry);
          default -> {
            long max = switch (field) {
              case "row", "col" -> "GO_PLACE".equals(type) ? 18 : 14;
              case "fromRow", "toRow" -> 9;
              case "fromCol", "toCol" -> 8;
              case "propertyId" -> 39;
              case "amount", "giveCash", "receiveCash" -> 1_000_000_000_000L;
              case "targetSeat", "poisonTarget" -> type.startsWith("WEREWOLF_") ? 7 : 3;
              default -> 3;
            };
            if (!entry.isIntegralNumber() || !entry.canConvertToLong()
                || entry.longValue() < 0 || entry.longValue() > max) {
              throw new IllegalArgumentException("动作数值越界");
            }
            if (field.equals("amount") && (entry.longValue() < 100 || entry.longValue() % 100 != 0)) {
              throw new IllegalArgumentException("报价须为至少一游戏币的整数金额");
            }
          }
        }
      }
      if (value.has("cards")) {
        JsonNode cards = value.get("cards");
        Set<Integer> unique = new HashSet<>();
        if (!cards.isArray() || cards.isEmpty() || cards.size() > 20) {
          throw new IllegalArgumentException("出牌列表无效");
        }
        for (JsonNode card : cards) {
          if (!card.isIntegralNumber() || !card.canConvertToInt() || card.intValue() < 0
              || card.intValue() > 53 || !unique.add(card.intValue())) {
            throw new IllegalArgumentException("牌面无效或重复");
          }
        }
      }
      value = value.deepCopy();
    }

    /** 跳棋路径是 17×17 中国跳棋与 8×8 国际跳棋的并集上界，坐标与重复由引擎再裁决。 */
    private static void path(JsonNode value) {
      if (!value.isArray() || value.size() < 2 || value.size() > 24) {
        throw new IllegalArgumentException("跳棋路径无效");
      }
      Set<String> unique = new HashSet<>();
      for (JsonNode point : value) {
        if (!point.isObject() || point.size() != 2 || !point.has("row") || !point.has("col")) {
          throw new IllegalArgumentException("跳棋路径点无效");
        }
        JsonNode row = point.get("row");
        JsonNode col = point.get("col");
        if (!row.isIntegralNumber() || !row.canConvertToInt() || row.intValue() < 0
            || row.intValue() > 16 || !col.isIntegralNumber() || !col.canConvertToInt()
            || col.intValue() < 0 || col.intValue() > 16) {
          throw new IllegalArgumentException("跳棋路径坐标无效");
        }
        if (!unique.add(row.intValue() + "," + col.intValue())) {
          throw new IllegalArgumentException("跳棋路径不能重复经过同一洞");
        }
      }
    }

    /** 发言正文只允许玩家或模型提交有界文本，不能夹带额外结构。 */
    private static void message(JsonNode value) {
      if (!value.isTextual() || value.textValue().length() > 240) {
        throw new IllegalArgumentException("发言正文无效");
      }
    }

    private static void properties(JsonNode values) {
      if (!values.isArray() || values.size() > 28) {
        throw new IllegalArgumentException("地产清单无效");
      }
      Set<Integer> unique = new HashSet<>();
      for (JsonNode property : values) {
        if (!property.isIntegralNumber() || !property.canConvertToInt()
            || property.intValue() < 0 || property.intValue() > 39 || !unique.add(property.intValue())) {
          throw new IllegalArgumentException("地产编号无效或重复");
        }
      }
    }

    private static void jailCards(JsonNode values) {
      if (!values.isArray() || values.size() > 2) {
        throw new IllegalArgumentException("出狱卡清单无效");
      }
      Set<String> unique = new HashSet<>();
      for (JsonNode card : values) {
        jailCard(card);
        if (!unique.add(card.textValue())) {
          throw new IllegalArgumentException("出狱卡重复");
        }
      }
    }

    private static void jailCard(JsonNode value) {
      if (!value.isTextual() || !Set.of("CHANCE_JAIL", "COMMUNITY_JAIL").contains(value.textValue())) {
        throw new IllegalArgumentException("出狱卡编号无效");
      }
    }
  }

  public static final class ActionReader extends JsonDeserializer<Action> {
    @Override
    public Action deserialize(JsonParser parser, DeserializationContext context) throws IOException {
      // 嵌套值使用当前上下文读取；尾随内容由最外层请求解析统一检查。
      JsonNode node = context.readTree(parser);
      if (!(node instanceof ObjectNode object)) {
        throw new IllegalArgumentException("动作必须是对象");
      }
      return new Action(object);
    }
  }

  /** 管理端凭证输入不参与日志与自动 toString 输出。 */
  public static final class ModelInput {
    public Long id;
    public Long version;
    @NotBlank @Size(max = 60) public String name;
    @Pattern(regexp = "TEXT|DECISION") @NotNull public String kind;
    @Pattern(regexp = "OPENAI|TYPESAFE|ALIYUN") @NotNull public String provider;
    @NotBlank @Size(max = 500) public String baseUrl;
    @NotBlank @Size(max = 100) public String model;
    public boolean enabled;
    @Pattern(regexp = "ENV|ENCRYPTED") @NotNull public String credentialType;
    @Size(max = 4096) public String credential;
    public Boolean configured;
    @Pattern(regexp = "JSON_SCHEMA|JSON_OBJECT|TEXT") @NotNull public String structuredOutput;
    @Pattern(regexp = "NONE|REASONING_EFFORT|ENABLE_THINKING") @NotNull public String thinkingType;
    @Pattern(regexp = "|none|minimal|low|medium|high") public String reasoningEffort;
    public boolean thinkingEnabled;
    @Min(16) @Max(8192) public int maxTokens;
    @Min(256) @Max(32768) public int contextTokens;
    @Min(1) @Max(40) public int timeoutSeconds;
    // 加法能力字段未提交时保留原配置；新配置采用不发送额外参数的安全默认。
    public Boolean defaultModel;
    @DecimalMin("0.0") @DecimalMax("2.0") public Double temperature;
    @Min(0) @Max(8192) public Integer thinkingBudget;
    @Size(max = 6)
    public List<@NotNull @Pattern(regexp = "none|minimal|low|medium|high") String> reasoningEfforts;

    @JsonAnySetter
    public void unknown(String name, JsonNode value) {
      throw new IllegalArgumentException("不允许额外模型参数");
    }
  }

  public record Quota(
      @Min(1) @Max(100000) long dailyCalls,
      @Min(1024) @Max(1000000000) long dailyTokens,
      @Min(1) @Max(600) int rpm,
      @Min(1) @Max(8) int concurrency,
      long usedCalls,
      long usedTokens) {}
}
