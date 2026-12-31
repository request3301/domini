package io.domini;

import android.content.*;
import android.security.keystore.*;
import android.util.Base64;
import java.io.*;
import java.net.*;
import java.security.KeyStore;
import javax.crypto.*;
import javax.crypto.spec.GCMParameterSpec;
import org.json.*;

final class Nord {
  static SharedPreferences prefs(Context c) {
    return c.getSharedPreferences("settings", 0);
  }

  static String request(String path, String token) throws Exception {
    HttpURLConnection c =
        (HttpURLConnection) new URL("https://api.nordvpn.com/v1/" + path).openConnection();
    c.setInstanceFollowRedirects(false);
    c.setConnectTimeout(9000);
    c.setReadTimeout(9000);
    if (token != null)
      c.setRequestProperty(
          "Authorization", "Basic " + encode(("token:" + token).getBytes("UTF-8")));
    try (InputStream in = c.getInputStream()) {
      ByteArrayOutputStream bytes = new ByteArrayOutputStream();
      byte[] b = new byte[4096];
      int n;
      while ((n = in.read(b)) != -1) bytes.write(b, 0, n);
      return bytes.toString("UTF-8");
    } finally {
      c.disconnect();
    }
  }

  static String encode(byte[] bytes) {
    return Base64.encodeToString(bytes, Base64.NO_WRAP);
  }

  static byte[] decode(String s) {
    return Base64.decode(s, Base64.DEFAULT);
  }

  static SecretKey secret() throws Exception {
    KeyStore store = KeyStore.getInstance("AndroidKeyStore");
    store.load(null);
    if (store.containsAlias("nord")) return (SecretKey) store.getKey("nord", null);
    KeyGenerator gen = KeyGenerator.getInstance("AES", "AndroidKeyStore");
    gen.init(
        new KeyGenParameterSpec.Builder(
                "nord", KeyProperties.PURPOSE_ENCRYPT | KeyProperties.PURPOSE_DECRYPT)
            .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
            .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
            .build());
    return gen.generateKey();
  }

  static void link(Context c, String token) throws Exception {
    String key =
        new JSONObject(request("users/services/credentials", token))
            .getString("nordlynx_private_key");
    saveKey(c, decode(key));
  }

  static void saveKey(Context c, byte[] data) throws Exception {
    if (data.length != 32) throw new IOException();
    Cipher aes = Cipher.getInstance("AES/GCM/NoPadding");
    aes.init(Cipher.ENCRYPT_MODE, secret());
    if (!prefs(c)
        .edit()
        .remove("guide")
        .putBoolean("connectAfterLink", true)
        .putString("iv", encode(aes.getIV()))
        .putString("key", encode(aes.doFinal(data)))
        .commit()) throw new IOException();
  }

  static byte[] readKey(Context c) throws Exception {
    SharedPreferences p = prefs(c);
    Cipher aes = Cipher.getInstance("AES/GCM/NoPadding");
    aes.init(
        Cipher.DECRYPT_MODE, secret(), new GCMParameterSpec(128, decode(p.getString("iv", ""))));
    return aes.doFinal(decode(p.getString("key", "")));
  }

  static JSONObject session(Context c) throws Exception {
    SharedPreferences p = prefs(c);
    String key = encode(readKey(c));
    int country = p.getInt("country", 0);
    String filter = country > 0 ? "&filters%5Bcountry_id%5D=" + country : "";
    JSONObject s =
        new JSONArray(
                request(
                    "servers/recommendations?filters%5Bservers_technologies%5D%5Bidentifier%5D=wireguard_udp&limit=1"
                        + filter,
                    null))
            .getJSONObject(0);
    if (country > 0
        && s.getJSONArray("locations").getJSONObject(0).getJSONObject("country").getInt("id")
            != country) throw new IOException();
    JSONArray tech = s.getJSONArray("technologies");
    for (int i = 0; i < tech.length(); i++) {
      JSONObject t = tech.getJSONObject(i);
      if (!t.getString("identifier").equals("wireguard_udp")) continue;
      JSONArray meta = t.getJSONArray("metadata");
      for (int j = 0; j < meta.length(); j++) {
        JSONObject m = meta.getJSONObject(j);
        if (m.getString("name").equals("public_key"))
          return new JSONObject()
              .put("Private", key)
              .put("Public", m.getString("value"))
              .put("Server", s.getString("station"))
              .put("Name", s.getString("name"));
      }
    }
    throw new IOException();
  }
}
