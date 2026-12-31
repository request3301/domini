package io.domini;

import static org.junit.Assert.*;

import com.google.zxing.*;
import com.google.zxing.common.*;
import com.google.zxing.qrcode.QRCodeReader;
import java.util.Base64;
import org.junit.Test;

public class QrCodeTest {
  @Test
  public void roundTrip() throws Exception {
    byte[] key = new byte[32];
    for (int i = 0; i < key.length; i++) key[i] = (byte) (i * 13);
    BitMatrix m = QrCode.generate(key);
    int n = m.getWidth();
    int[] pixels = new int[n * n];
    for (int y = 0; y < n; y++)
      for (int x = 0; x < n; x++) pixels[y * n + x] = m.get(x, y) ? 0 : 0xffffff;
    BinaryBitmap image =
        new BinaryBitmap(new HybridBinarizer(new RGBLuminanceSource(n, n, pixels)));
    String text =
        new QRCodeReader()
            .decode(image, java.util.Collections.singletonMap(DecodeHintType.PURE_BARCODE, true))
            .getText();
    assertArrayEquals(key, QrCode.parse(text));
  }

  @Test
  public void rejectsUnknownOrInvalidCodes() {
    String empty = Base64.getEncoder().encodeToString(new byte[32]);
    for (String code :
        new String[] {
          "https://example.com",
          "domini:nordlynx:2:" + empty,
          "domini:nordlynx:1:" + empty,
          "domini:nordlynx:1:abcd",
          "domini:nordlynx:1:!" + empty.substring(1)
        }) assertThrows(IllegalArgumentException.class, () -> QrCode.parse(code));
  }
}
