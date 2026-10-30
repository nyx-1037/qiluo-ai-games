package com.qiluo.common.game.spi;

/** 凭证及部署级出站边界。 */
public interface ModelSecurity {
  void validateEndpoint(String endpoint);
  String storeCredential(String type, String input);
  boolean configured(String reference);
}
