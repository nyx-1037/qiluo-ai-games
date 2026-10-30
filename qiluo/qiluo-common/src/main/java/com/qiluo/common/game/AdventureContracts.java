package com.qiluo.common.game;

import com.fasterxml.jackson.annotation.JsonIgnore;
import jakarta.validation.Valid;
import jakarta.validation.constraints.AssertTrue;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.PositiveOrZero;
import jakarta.validation.constraints.Size;

/** 独立冒险入参契约；不扩展棋类的动作或可信身份字段。 */
public final class AdventureContracts {
  private AdventureContracts() {}

  /** 发行时固定的原创剧本标识。 */
  public enum ScriptId { HARBOR, SPACE, MOUNTAIN, FOREST, CUSTOM }

  /** 世界题材只影响叙事，不授予规则权限。 */
  public enum Genre { MYSTERY, SCI_FI, FANTASY, COZY }

  /** 短篇一章，标准篇三章。 */
  public enum Length { SHORT, STANDARD }

  /** 所有文字都是不可信素材，使用模型前必须独立审核。 */
  public record World(
      @NotBlank @Size(max = 40) String name,
      @NotNull Genre genre,
      @NotBlank @Size(max = 80) String role,
      @NotBlank @Size(max = 1200) String lore,
      @NotNull @Size(max = 200) String exclusions) {}

  /** Boolean 包装类型确保缺失 useModel 与显式 false 可区分。 */
  public record Create(
      @NotBlank @Pattern(regexp = "[a-zA-Z0-9_-]{1,64}") String commandId,
      @NotNull ScriptId scriptId,
      @NotNull @Valid World world,
      @NotNull Length length,
      @Positive Long textModelId,
      @NotNull Boolean useModel) {
    @AssertTrue
    @JsonIgnore
    public boolean isCustomModelEnabled() {
      return scriptId != ScriptId.CUSTOM || Boolean.TRUE.equals(useModel);
    }
  }

  /** 玩家只提交当前选项或待解释的自由意图，二者必须恰有一个。 */
  public record Action(
      @NotBlank @Pattern(regexp = "[a-zA-Z0-9_-]{1,64}") String commandId,
      @NotNull @PositiveOrZero Long expectedVersion,
      @Size(max = 64) String choiceId,
      @Size(max = 300) String text) {
    @AssertTrue
    @JsonIgnore
    public boolean isExactlyOneIntent() {
      return choiceId != null && !choiceId.isBlank() && text == null
          || text != null && !text.isBlank() && choiceId == null;
    }
  }

  /** 放弃也使用稳定命令及乐观版本，不能覆盖并发推进。 */
  public record Abandon(
      @NotBlank @Pattern(regexp = "[a-zA-Z0-9_-]{1,64}") String commandId,
      @NotNull @PositiveOrZero Long expectedVersion) {}
}
