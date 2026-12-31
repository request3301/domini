package io.domini;

import android.Manifest;
import android.app.*;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.graphics.*;
import android.graphics.drawable.BitmapDrawable;
import android.view.WindowManager;
import android.widget.ImageView;
import com.google.zxing.BarcodeFormat;
import com.google.zxing.common.BitMatrix;
import com.journeyapps.barcodescanner.*;
import java.util.Collections;

final class QrTransfer {
  static final int CAMERA = 20, UNLOCK = 21;
  private final Home home;
  private AlertDialog dialog;

  QrTransfer(Home home) {
    this.home = home;
  }

  void close() {
    if (dialog != null) dialog.dismiss();
    dialog = null;
  }

  private void show(AlertDialog.Builder builder) {
    close();
    dialog = builder.create();
    dialog.getWindow().addFlags(WindowManager.LayoutParams.FLAG_SECURE);
    dialog.show();
  }

  void requestExport() {
    show(
        new AlertDialog.Builder(home)
            .setTitle("Show NordVPN QR code?")
            .setMessage(
                "Anyone who copies this code can use your VPN key. Only scan it on a device you"
                    + " trust.")
            .setNegativeButton("Cancel", null)
            .setPositiveButton(
                "Show code",
                (d, w) -> {
                  KeyguardManager guard = home.getSystemService(KeyguardManager.class);
                  if (!guard.isDeviceSecure()) {
                    display();
                    return;
                  }
                  Intent unlock =
                      guard.createConfirmDeviceCredentialIntent("Show NordVPN QR code", null);
                  if (unlock != null) home.startActivityForResult(unlock, UNLOCK);
                  else home.toast("Couldn’t verify your screen lock.");
                }));
  }

  void display() {
    try {
      byte[] key = Nord.readKey(home);
      try {
        displayCode(QrCode.generate(key));
      } finally {
        java.util.Arrays.fill(key, (byte) 0);
      }
    } catch (Exception e) {
      home.toast("Couldn’t read the saved VPN key. Try linking NordVPN again.");
    }
  }

  void displayCode(BitMatrix matrix) {
    int size = matrix.getWidth();
    Bitmap bitmap = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888);
    for (int y = 0; y < size; y++)
      for (int x = 0; x < size; x++)
        bitmap.setPixel(x, y, matrix.get(x, y) ? Color.BLACK : Color.WHITE);
    BitmapDrawable code = new BitmapDrawable(home.getResources(), bitmap);
    code.setFilterBitmap(false);
    ImageView image = new ImageView(home);
    image.setAdjustViewBounds(true);
    image.setMinimumHeight(home.dp(240));
    image.setMaxHeight(home.dp(320));
    image.setImageDrawable(code);
    image.setContentDescription("Private NordVPN connection code");
    show(
        new AlertDialog.Builder(home)
            .setTitle("Scan on your other device")
            .setMessage(
                "Open Domini and tap Scan QR code. This view closes in 60 seconds. Copies of the"
                    + " code remain valid.")
            .setView(image)
            .setPositiveButton("Done", null));
    AlertDialog shown = dialog;
    Runnable hide = shown::dismiss;
    shown.setOnDismissListener(
        d -> {
          image.removeCallbacks(hide);
          image.setImageDrawable(null);
          bitmap.eraseColor(Color.BLACK);
          if (dialog == shown) dialog = null;
        });
    image.postDelayed(hide, 60000);
  }

  void requestScan() {
    if (home.checkSelfPermission(Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED)
      scan();
    else home.requestPermissions(new String[] {Manifest.permission.CAMERA}, CAMERA);
  }

  void scan() {
    BarcodeView camera = new BarcodeView(home);
    camera.setMinimumHeight(home.dp(280));
    camera.setDecoderFactory(
        new DefaultDecoderFactory(Collections.singleton(BarcodeFormat.QR_CODE)));
    show(
        new AlertDialog.Builder(home)
            .setTitle("Scan QR code")
            .setMessage(
                "On your linked device, open Domini and tap Show QR code. Center the code below.")
            .setView(camera)
            .setNegativeButton("Cancel", null));
    AlertDialog scanner = dialog;
    scanner.setOnDismissListener(
        d -> {
          camera.stopDecoding();
          camera.pause();
          if (dialog == scanner) dialog = null;
        });
    camera.addStateListener(
        new CameraPreview.StateListener() {
          public void previewSized() {}

          public void previewStarted() {}

          public void previewStopped() {}

          public void cameraClosed() {}

          public void cameraError(Exception e) {
            if (!scanner.isShowing()) return;
            scanner.dismiss();
            home.toast("Camera unavailable. Try again or use a NordVPN token.");
          }
        });
    camera.decodeSingle(
        result -> {
          if (!scanner.isShowing()) return;
          scanner.dismiss();
          try {
            byte[] key = QrCode.parse(result.getText());
            show(
                new AlertDialog.Builder(home)
                    .setTitle("Link NordVPN?")
                    .setMessage(
                        "Only import a code from a device you trust. Domini will save the VPN key"
                            + " on this device.")
                    .setNegativeButton("Cancel", null)
                    .setPositiveButton(
                        "Import and connect", (d, w) -> home.importKey(key.clone())));
            dialog.setOnDismissListener(d -> java.util.Arrays.fill(key, (byte) 0));
          } catch (IllegalArgumentException e) {
            home.toast("Invalid Domini QR code. Scan the code from your linked device.");
          }
        });
    camera.resume();
  }
}
