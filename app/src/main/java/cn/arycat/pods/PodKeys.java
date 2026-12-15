// SPDX-License-Identifier: GPL-3.0-only
package cn.arycat.pods;

import java.security.GeneralSecurityException;
import java.util.Arrays;
import java.util.Base64;
import javax.crypto.Cipher;
import javax.crypto.spec.SecretKeySpec;

final class PodKeys {
  static byte[] parse(String text) {
    String v = text.trim().replaceFirst("(?i)^0x", "");
    String hex = v.replaceAll("[\\s:-]", "");
    byte[] bytes;
    if (hex.matches("[0-9A-Fa-f]{32}")) {
      bytes = new byte[16];
      for (int i = 0; i < 16; i++)
        bytes[i] = (byte) Integer.parseInt(hex.substring(2 * i, 2 * i + 2), 16);
    } else bytes = Base64.getDecoder().decode(v);
    if (bytes.length != 16) throw new IllegalArgumentException("需要 16 字节");
    return bytes;
  }

  static byte[] block(byte[] key, byte[] input, boolean encrypt) {
    try {
      Cipher c = Cipher.getInstance("AES/ECB/NoPadding");
      c.init(encrypt ? Cipher.ENCRYPT_MODE : Cipher.DECRYPT_MODE, new SecretKeySpec(key, "AES"));
      return c.doFinal(input);
    } catch (GeneralSecurityException e) {
      throw new IllegalArgumentException(e);
    }
  }

  private static boolean matches(byte[] key, byte[] address) {
    byte[] block = new byte[16];
    System.arraycopy(address, 0, block, 13, 3);
    byte[] digest = block(key, block, true);
    return digest[13] == address[3] && digest[14] == address[4] && digest[15] == address[5];
  }

  static boolean identifies(byte[] irk, String mac) {
    if (irk == null || mac == null || !mac.matches("(?i)([0-9a-f]{2}:){5}[0-9a-f]{2}"))
      return false;
    String[] parts = mac.split(":");
    byte[] address = new byte[6];
    for (int i = 0; i < 6; i++) address[i] = (byte) Integer.parseInt(parts[i], 16);
    if ((address[0] & 0xc0) != 0x40) return false;
    if (matches(irk, address)) return true;
    // AirPods and OS configuration exports can serialize an IRK in opposite byte orders.
    byte[] reversed = new byte[16];
    for (int i = 0; i < 16; i++) reversed[i] = irk[15 - i];
    return matches(reversed, address);
  }

  static int[] exact(byte[] key, byte[] payload, Frame coarse) {
    if (key == null || payload.length != 27) return null;
    byte[] plain = block(key, Arrays.copyOfRange(payload, 11, 27), false);
    boolean left = (payload[5] & 32) != 0;
    int[] values = {plain[left ? 1 : 2] & 255, plain[left ? 2 : 1] & 255, plain[3] & 255};
    int[] rough = {coarse.left, coarse.right, coarse.box};
    for (int i = 0; i < 3; i++) {
      if (values[i] == 255) continue;
      int n = values[i] & 127;
      if (n > 100 || (rough[i] >= 0 && Math.abs(rough[i] - n) > 10)) return null;
    }
    return values;
  }
}
