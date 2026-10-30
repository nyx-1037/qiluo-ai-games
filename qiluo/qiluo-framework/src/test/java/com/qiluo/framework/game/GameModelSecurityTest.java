package com.qiluo.framework.game;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.qiluo.common.game.GameException;
import java.net.InetAddress;
import java.security.SecureRandom;
import java.util.Base64;
import java.util.HashMap;
import java.util.Map;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.NullAndEmptySource;
import org.junit.jupiter.params.provider.ValueSource;

/** 凭证与源站策略纯单元测试：测试密钥现场生成，不连接任何外部地址。 */
class GameModelSecurityTest {
  private final Map<String, String> environment = new HashMap<>();
  private GameModelSecurity security;

  @BeforeEach
  void setup() {
    environment.put("QILUO_GAME_MASTER_KEY", randomValue(32));
    security = new GameModelSecurity("", "", environment::get);
  }

  private String randomValue(int bytes) {
    byte[] value = new byte[bytes];
    new SecureRandom().nextBytes(value);
    return Base64.getEncoder().encodeToString(value);
  }

  @Test
  void Credential_AesGcm_RoundTripsWithUniqueNonceAndNoPlaintext() {
    String secret = randomValue(48);
    String first = security.storeCredential("ENCRYPTED", secret);
    String second = security.storeCredential("ENCRYPTED", secret);
    assertTrue(first.startsWith("gcm:v1:"));
    assertNotEquals(first, second);
    assertFalse(first.contains(secret));
    assertEquals(secret, security.resolveCredential(first));
    assertEquals(secret, security.resolveCredential(second));
    assertTrue(security.configured(first));
  }

  @Test
  void Credential_TamperedOrWrongKey_FailsWithoutExposingCause() {
    String secret = randomValue(24);
    String reference = security.storeCredential("ENCRYPTED", secret);
    byte[] encrypted = Base64.getDecoder().decode(reference.substring(7));
    encrypted[encrypted.length - 1] ^= 1;
    String tampered = "gcm:v1:" + Base64.getEncoder().encodeToString(encrypted);
    GameException error = assertThrows(GameException.class, () -> security.resolveCredential(tampered));
    assertEquals("凭证不可用", error.getMessage());
    assertNull(error.getCause());
    assertFalse(security.configured(tampered));
    environment.put("QILUO_GAME_MASTER_KEY", randomValue(32));
    assertFalse(security.configured(reference));
    assertFalse(error.toString().contains(secret));
  }

  @ParameterizedTest
  @NullAndEmptySource
  @ValueSource(strings = {"not-base64", "YQ=="})
  void Credential_MasterKeyMissingOrInvalid_NeverFallsBackToPlaintext(String master) {
    environment.put("QILUO_GAME_MASTER_KEY", master);
    String secret = randomValue(24);
    GameException error = assertThrows(GameException.class,
        () -> security.storeCredential("ENCRYPTED", secret));
    assertFalse(error.toString().contains(secret));
    assertNull(error.getCause());
  }

  @Test
  void Credential_EnvironmentReference_ReadsOnlyDedicatedNamespace() {
    String name = "QILUO_GAME_MODEL_UNIT_TEST";
    String secret = randomValue(24);
    environment.put(name, secret);
    String reference = security.storeCredential("ENV", name);
    assertEquals("env:" + name, reference);
    assertEquals(secret, security.resolveCredential(reference));
    assertFalse(security.configured("env:QILUO_GAME_MASTER_KEY"));
    assertFalse(security.configured("env:PATH"));
    assertFalse(security.configured("env:QILUO_GAME_MODEL_bad"));
    environment.put(name, secret + "\r\n");
    assertFalse(security.configured(reference));
    environment.remove(name);
    assertFalse(security.configured(reference));
  }

  @ParameterizedTest
  @NullAndEmptySource
  @ValueSource(strings = {" ", "line\nbreak", "line\rbreak"})
  void Credential_InvalidInput_RejectsBeforeStorage(String input) {
    assertThrows(GameException.class, () -> security.storeCredential("ENCRYPTED", input));
  }

  @ParameterizedTest
  @ValueSource(strings = {"file:///private", "ftp://127.0.0.1/v1", "https://u:p@127.0.0.1/v1",
      "https://127.0.0.1/v1?key=value", "https://127.0.0.1/v1#fragment",
      "https://127.0.0.1:444/v1", "https://127.0.0.1/%2e%2e/private",
      "https://127.0.0.1/../private", "https://[fe80::1%25eth0]/v1"})
  void Endpoint_UntrustedSyntaxOrOrigin_IsRejected(String endpoint) {
    GameModelSecurity policy = new GameModelSecurity("https://127.0.0.1",
        "https://127.0.0.1", environment::get);
    assertThrows(GameException.class, () -> policy.validateEndpoint(endpoint));
  }

  @Test
  void Endpoint_PrivateHttp_RequiresBothDeploymentPermissions() {
    String origin = "http://127.0.0.1:12345";
    assertThrows(GameException.class, () -> new GameModelSecurity(origin, "", environment::get)
        .validateEndpoint(origin + "/v1"));
    assertThrows(GameException.class, () -> new GameModelSecurity("", origin, environment::get)
        .validateEndpoint(origin + "/v1"));
    assertDoesNotThrow(() -> new GameModelSecurity(origin, origin, environment::get)
        .validateEndpoint(origin + "/v1"));
  }

  @ParameterizedTest
  @ValueSource(strings = {"169.254.169.254", "100.100.100.200", "fd00:ec2::254",
      "fe80::1", "0.0.0.0", "224.0.0.1", "255.255.255.255", "::", "ff02::1",
      "64:ff9b::a9fe:a9fe", "2002:a9fe:a9fe::1", "2001:0::1", "::169.254.169.254"})
  void Address_MetadataAndTransitionRoutes_RejectsEvenWithPrivatePermission(String address)
      throws Exception {
    InetAddress parsed = InetAddress.getByName(address);
    assertThrows(GameException.class, () -> security.validateAddress(parsed, true));
    assertThrows(GameException.class, () -> security.validateAddress(parsed, false));
  }

  @ParameterizedTest
  @ValueSource(strings = {"127.0.0.1", "10.1.2.3", "172.16.0.1", "192.168.0.1", "100.64.0.1",
      "192.0.2.1", "198.18.0.1", "198.51.100.1", "203.0.113.1", "::1", "fd12::1"})
  void Address_PrivateOrSpecialUse_RequiresExplicitPermission(String address) throws Exception {
    InetAddress parsed = InetAddress.getByName(address);
    assertThrows(GameException.class, () -> security.validateAddress(parsed, false));
    assertDoesNotThrow(() -> security.validateAddress(parsed, true));
  }

  @ParameterizedTest
  @ValueSource(strings = {"8.8.8.8", "1.1.1.1", "2606:4700:4700::1111"})
  void Address_PublicLiteral_PassesAddressPolicyWithoutConnecting(String address) throws Exception {
    assertDoesNotThrow(() -> security.validateAddress(InetAddress.getByName(address), false));
  }
}
