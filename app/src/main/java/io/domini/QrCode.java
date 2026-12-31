package io.domini;

import com.google.zxing.BarcodeFormat;
import com.google.zxing.WriterException;
import com.google.zxing.common.BitMatrix;
import com.google.zxing.qrcode.QRCodeWriter;
import java.util.Base64;

final class QrCode {
  private static final String PREFIX = "domini:nordlynx:1:";

  static BitMatrix generate(byte[] key) throws WriterException {
    String payload = PREFIX + Base64.getEncoder().encodeToString(key);
    return new QRCodeWriter().encode(payload, BarcodeFormat.QR_CODE, 0, 0);
  }

  static byte[] parse(String text) {
    if (text == null || !text.startsWith(PREFIX) || text.length() != PREFIX.length() + 44)
      throw new IllegalArgumentException();
    String encoded = text.substring(PREFIX.length());
    byte[] key = Base64.getDecoder().decode(encoded);
    if (key.length != 32 || !Base64.getEncoder().encodeToString(key).equals(encoded))
      throw new IllegalArgumentException();
    for (byte b : key) if (b != 0) return key;
    throw new IllegalArgumentException();
  }
}
