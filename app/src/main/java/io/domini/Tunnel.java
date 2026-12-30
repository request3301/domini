package io.domini;

import android.app.*;
import android.content.*;
import android.net.*;
import android.os.*;
import android.system.OsConstants;
import java.io.*;
import java.util.*;
import org.json.JSONObject;

public class Tunnel extends VpnService {
  static volatile boolean running, connected;
  private static Tunnel active;
  static String status = "Disconnected";
  static final Set<Runnable> listeners = new HashSet<>();
  final Handler main = new Handler(Looper.getMainLooper());
  volatile java.lang.Process child;
  volatile LocalServerSocket socket;
  volatile ParcelFileDescriptor tun;
  volatile boolean stopped;

  static boolean configured(Context c) {
    return Nord.prefs(c).contains("key");
  }

  static void toggle(Context c) {
    Intent i = new Intent(c, Tunnel.class);
    if (active != null) {
      active.finishTunnel("Disconnected");
    } else if (running) {
      // A second tap can arrive before Android delivers onStartCommand.
      running = false;
      c.stopService(i);
      update("Disconnected");
    } else {
      try {
        c.startForegroundService(i);
      } catch (IllegalStateException | SecurityException e) {
        update("Open Domini to connect");
        return;
      }
      running = true;
      update("Connecting…");
    }
  }

  static PendingIntent home(Context c) {
    return PendingIntent.getActivity(c, 0, new Intent(c, Home.class), PendingIntent.FLAG_IMMUTABLE);
  }

  static void update(String s) {
    status = s;
    for (Runnable r : new HashSet<>(listeners)) r.run();
  }

  Notification notification() {
    return new Notification.Builder(this, "routing")
        .setSmallIcon(R.drawable.route)
        .setContentTitle("Domini")
        .setContentText(status)
        .setContentIntent(home(this))
        .setOngoing(true)
        .build();
  }

  public int onStartCommand(Intent intent, int flags, int id) {
    if (!running || active != null || stopped) return START_NOT_STICKY;
    active = this;
    getSystemService(NotificationManager.class)
        .createNotificationChannel(
            new NotificationChannel("routing", "Routing", NotificationManager.IMPORTANCE_LOW));
    startForeground(1, notification());
    main.postDelayed(
        () -> {
          if (!connected) finishTunnel("Connection timed out");
        },
        30000);
    new Thread(this::connect).start();
    return START_NOT_STICKY;
  }

  void finishTunnel(String message) {
    if (stopped) return;
    stopSelf();
    cleanup();
    update(message);
    Updates.afterDisconnect(this);
  }

  void connect() {
    String error = "Couldn’t load a NordVPN server. Check your network or relink.";
    try {
      JSONObject config = Nord.session(this);
      if (stopped) return;
      error = "Couldn’t start Android VPN";
      tun =
          new Builder()
              .setSession("Domini")
              .setMtu(1280)
              .addAddress("192.0.2.1", 32)
              .addDnsServer("198.18.0.1")
              .addRoute("198.18.0.0", 15)
              .allowFamily(OsConstants.AF_INET6)
              .addDisallowedApplication(getPackageName())
              .setMetered(false)
              .establish();
      if (tun == null) throw new IOException();
      error = "Couldn’t start the router";
      String address = "domini-" + UUID.randomUUID();
      socket = new LocalServerSocket(address);
      child =
          new ProcessBuilder(getApplicationInfo().nativeLibraryDir + "/libdomini.so", address)
              .start();
      if (stopped) return;
      child.getOutputStream().write((config.toString() + "\n").getBytes("UTF-8"));
      child.getOutputStream().flush();
      try (LocalSocket peer = socket.accept()) {
        if (peer.getPeerCredentials().getUid() != android.os.Process.myUid())
          throw new IOException();
        peer.setFileDescriptorsForSend(new FileDescriptor[] {tun.getFileDescriptor()});
        peer.getOutputStream().write(1);
      }
      socket.close();
      BufferedReader lines = new BufferedReader(new InputStreamReader(child.getInputStream()));
      if (!"started".equals(lines.readLine())) throw new IOException();
      error = "NordVPN didn’t respond. Try again or relink.";
      if (!"ready".equals(lines.readLine())) throw new IOException();
      main.post(
          () -> {
            if (!stopped) {
              connected = true;
              update("Connected · " + config.optString("Name"));
              startForeground(1, notification());
            }
          });
      error = "Tunnel interrupted";
      child.waitFor();
    } catch (Exception ignored) {
    } finally {
      String message = error;
      if (stopped) release();
      else main.post(() -> finishTunnel(message));
    }
  }

  void release() {
    if (child != null) child.destroyForcibly();
    try {
      if (socket != null) socket.close();
    } catch (IOException ignored) {
    }
    try {
      if (tun != null) tun.close();
    } catch (IOException ignored) {
    }
  }

  void cleanup() {
    active = null;
    stopped = true;
    main.removeCallbacksAndMessages(null);
    release();
    running = connected = false;
    stopForeground(STOP_FOREGROUND_REMOVE);
  }

  public void onRevoke() {
    main.post(() -> finishTunnel("VPN permission revoked"));
  }

  public void onDestroy() {
    if (active == this) {
      cleanup();
      update("Disconnected");
    }
    super.onDestroy();
  }
}
