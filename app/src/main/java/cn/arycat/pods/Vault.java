// SPDX-License-Identifier: GPL-3.0-only
package cn.arycat.pods;

import android.content.*;
import android.security.keystore.*;
import java.security.*;
import java.util.*;
import javax.crypto.*;
import javax.crypto.spec.GCMParameterSpec;

final class Vault {
  private static final String ALIAS = "podslink.paired.keys.v1";

  private static SecretKey wrapping() throws GeneralSecurityException, java.io.IOException {
    KeyStore ks = KeyStore.getInstance("AndroidKeyStore");
    ks.load(null);
    SecretKey found = (SecretKey) ks.getKey(ALIAS, null);
    if (found != null) return found;
    KeyGenerator gen = KeyGenerator.getInstance("AES", "AndroidKeyStore");
    gen.init(
        new KeyGenParameterSpec.Builder(
                ALIAS, KeyProperties.PURPOSE_ENCRYPT | KeyProperties.PURPOSE_DECRYPT)
            .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
            .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
            .build());
    return gen.generateKey();
  }

  private static String id(String mac, int type) {
    return "key." + mac + "." + type;
  }

  static boolean saved(SharedPreferences p, String mac, int type) {
    return p.contains(id(mac, type));
  }

  static synchronized boolean save(SharedPreferences p, String mac, byte[] irk, byte[] enc) {
    if (mac == null || mac.isEmpty() || (irk == null && enc == null)) return false;
    try {
      SharedPreferences.Editor edit = p.edit();
      SecretKey k = wrapping();
      for (int type : new int[] {1, 4}) {
        byte[] raw = type == 1 ? irk : enc;
        if (raw == null) continue;
        if (raw.length != 16) return false;
        String name = id(mac, type);
        Cipher c = Cipher.getInstance("AES/GCM/NoPadding");
        c.init(Cipher.ENCRYPT_MODE, k);
        c.updateAAD(name.getBytes(java.nio.charset.StandardCharsets.UTF_8));
        byte[] cipher = c.doFinal(raw), iv = c.getIV();
        edit.putString(
            name,
            Base64.getEncoder().encodeToString(iv)
                + "."
                + Base64.getEncoder().encodeToString(cipher));
      }
      edit.putLong("keysChanged", p.getLong("keysChanged", 0) + 1).apply();
      return true;
    } catch (Exception ex) {
      return false;
    }
  }

  static synchronized void forget(SharedPreferences p, String mac) {
    p.edit()
        .remove(id(mac, 1))
        .remove(id(mac, 4))
        .putLong("keysChanged", p.getLong("keysChanged", 0) + 1)
        .apply();
  }

  static synchronized byte[] load(SharedPreferences p, String mac, int type) {
    String name = id(mac, type), value = p.getString(name, null);
    if (value == null) return null;
    try {
      String[] pieces = value.split("\\.");
      Cipher c = Cipher.getInstance("AES/GCM/NoPadding");
      c.init(
          Cipher.DECRYPT_MODE,
          wrapping(),
          new GCMParameterSpec(128, Base64.getDecoder().decode(pieces[0])));
      c.updateAAD(name.getBytes(java.nio.charset.StandardCharsets.UTF_8));
      return c.doFinal(Base64.getDecoder().decode(pieces[1]));
    } catch (Exception e) {
      return null;
    }
  }
}
