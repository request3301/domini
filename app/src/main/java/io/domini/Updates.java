package io.domini;

import android.app.*;
import android.app.job.*;
import android.content.*;
import android.content.pm.*;
import android.net.Uri;
import android.os.*;
import android.provider.Settings;
import android.widget.Toast;
import java.io.*;
import java.net.*;
import java.util.concurrent.*;
import org.json.*;

public class Updates extends JobService {
  private static final String REPO = "request3301/domini";
  private static final int JOB = 120;
  private static final ExecutorService worker = Executors.newSingleThreadExecutor();
  private static final Handler main = new Handler(Looper.getMainLooper());
  static java.lang.ref.WeakReference<Home> home = new java.lang.ref.WeakReference<>(null);
  private static boolean busy;
  static boolean checking;
  private Future<?> download;

  static boolean enabled(Context c) {
    return Nord.prefs(c).getBoolean("autoUpdates", true);
  }

  static void setEnabled(Context c, boolean value) {
    Nord.prefs(c).edit().putBoolean("autoUpdates", value).apply();
    schedule(c);
  }

  static void schedule(Context c) {
    if (!"io.domini".equals(c.getPackageName())) return;
    JobScheduler jobs = c.getSystemService(JobScheduler.class);
    if (!enabled(c)) {
      jobs.cancel(JOB);
      return;
    }
    if (jobs.getPendingJob(JOB) == null)
      jobs.schedule(
          new JobInfo.Builder(JOB, new ComponentName(c, Updates.class))
              .setRequiredNetworkType(JobInfo.NETWORK_TYPE_ANY)
              .setPersisted(true)
              .setPeriodic(TimeUnit.DAYS.toMillis(1))
              .build());
  }

  private static File file(Context c) {
    return new File(c.getCacheDir(), "update.apk");
  }

  private static PackageInfo current(Context c) throws Exception {
    return c.getPackageManager()
        .getPackageInfo(c.getPackageName(), PackageManager.GET_SIGNING_CERTIFICATES);
  }

  static boolean available(Context c) {
    try {
      return file(c).isFile()
          && Nord.prefs(c).getLong("update", 0) > current(c).getLongVersionCode();
    } catch (Exception e) {
      return false;
    }
  }

  private static long verify(Context c, File apk) throws Exception {
    PackageInfo next =
        c.getPackageManager()
            .getPackageArchiveInfo(apk.getPath(), PackageManager.GET_SIGNING_CERTIFICATES);
    PackageInfo installed = current(c);
    if (next == null
        || !installed.packageName.equals(next.packageName)
        || next.getLongVersionCode() <= installed.getLongVersionCode()
        || !java.util.Arrays.equals(
            next.signingInfo.getApkContentsSigners(),
            installed.signingInfo.getApkContentsSigners())) throw new IOException();
    return next.getLongVersionCode();
  }

  private static void fetch(String url, OutputStream out, int limit) throws Exception {
    HttpURLConnection h = (HttpURLConnection) new URL(url).openConnection();
    h.setConnectTimeout(12000);
    h.setReadTimeout(20000);
    h.setRequestProperty("User-Agent", "Domini-Android");
    try (InputStream in = h.getInputStream()) {
      byte[] b = new byte[32768];
      int n;
      while ((n = in.read(b)) != -1) {
        if (Thread.currentThread().isInterrupted() || (limit -= n) < 0) throw new IOException();
        out.write(b, 0, n);
      }
    } finally {
      h.disconnect();
    }
  }

  static boolean newer(String tag, String installed) throws IOException {
    if (!tag.matches("v[0-9]+[.][0-9]+[.][0-9]+")) throw new IOException();
    String[] next = tag.substring(1).split("[.]");
    String[] current = installed.split("[.]");
    for (int i = 0; i < 3; i++) {
      int comparison = Integer.compare(Integer.parseInt(next[i]), Integer.parseInt(current[i]));
      if (comparison != 0) return comparison > 0;
    }
    return false;
  }

  private static void checkRelease(Context c) throws Exception {
    ByteArrayOutputStream body = new ByteArrayOutputStream();
    fetch("https://api.github.com/repos/" + REPO + "/releases/latest", body, 512 * 1024);
    String tag = new JSONObject(body.toString("UTF-8")).getString("tag_name");
    if (!newer(tag, current(c).versionName)) {
      if (!available(c)) file(c).delete();
      return;
    }
    if (available(c) && tag.equals(Nord.prefs(c).getString("tag", ""))) return;
    File temp = File.createTempFile("download", ".apk", c.getCacheDir());
    try {
      try (OutputStream out = new FileOutputStream(temp)) {
        fetch(
            "https://github.com/" + REPO + "/releases/download/" + tag + "/domini-arm64.apk",
            out,
            32 * 1024 * 1024);
      }
      long version = verify(c, temp);
      if (!temp.renameTo(file(c))) throw new IOException();
      Nord.prefs(c).edit().putLong("update", version).putString("tag", tag).apply();
    } finally {
      temp.delete();
    }
  }

  static void checkNow(Home activity) {
    if (checking) return;
    checking = true;
    activity.render();
    Context c = activity.getApplicationContext();
    worker.execute(
        () -> {
          String message;
          try {
            checkRelease(c);
            message = available(c) ? "Update ready" : "You’re up to date";
          } catch (Exception e) {
            message = "Couldn’t check for updates. Try again later.";
          }
          String result = message;
          main.post(
              () -> {
                checking = false;
                Home current = home.get();
                if (current == null) return;
                current.render();
                current.toast(result);
              });
        });
  }

  public boolean onStartJob(JobParameters args) {
    if (!enabled(this)) return false;
    download =
        worker.submit(
            () -> {
              try {
                checkRelease(this);
              } catch (Exception ignored) {
              }
              if (!Thread.currentThread().isInterrupted())
                main.post(
                    () -> {
                      if (home.get() != null) home.get().render();
                      if (!enabled(this) || !installIfReady(this, () -> jobFinished(args, false)))
                        jobFinished(args, false);
                    });
            });
    return true;
  }

  public boolean onStopJob(JobParameters args) {
    if (download != null) download.cancel(true);
    return false;
  }

  static void afterDisconnect(Context c) {
    if (enabled(c) && !Nord.prefs(c).getBoolean("confirm", false)) installIfReady(c, () -> {});
  }

  static void offer(Home activity) {
    if (enabled(activity)
        && !Tunnel.running
        && available(activity)
        && activity.getPackageManager().canRequestPackageInstalls()
        && !Nord.prefs(activity).getBoolean("confirm", false)) installIfReady(activity, () -> {});
  }

  static void request(Home activity) {
    if (!activity.getPackageManager().canRequestPackageInstalls()) {
      activity.startActivity(
          new Intent(
              Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
              Uri.parse("package:" + activity.getPackageName())));
      return;
    }
    installIfReady(activity, () -> {});
  }

  static boolean installIfReady(Context context, Runnable done) {
    Context c = context.getApplicationContext();
    if (busy
        || Tunnel.running
        || !available(c)
        || !c.getPackageManager().canRequestPackageInstalls()) return false;
    busy = true;
    worker.submit(
        () -> {
          PackageInstaller pi = c.getPackageManager().getPackageInstaller();
          int id = -1;
          try {
            verify(c, file(c));
            PackageInstaller.SessionParams params =
                new PackageInstaller.SessionParams(
                    PackageInstaller.SessionParams.MODE_FULL_INSTALL);
            params.setAppPackageName(c.getPackageName());
            if (Build.VERSION.SDK_INT >= 31)
              params.setRequireUserAction(PackageInstaller.SessionParams.USER_ACTION_NOT_REQUIRED);
            id = pi.createSession(params);
            try (PackageInstaller.Session session = pi.openSession(id);
                InputStream in = new FileInputStream(file(c));
                OutputStream out = session.openWrite("base.apk", 0, file(c).length())) {
              byte[] b = new byte[32768];
              int n;
              while ((n = in.read(b)) != -1) out.write(b, 0, n);
              session.fsync(out);
            }
            int sessionId = id;
            main.post(
                () -> {
                  try (PackageInstaller.Session session = pi.openSession(sessionId)) {
                    if (Tunnel.running) {
                      session.abandon();
                      return;
                    }
                    Intent result = new Intent(c, Result.class);
                    int flags = PendingIntent.FLAG_UPDATE_CURRENT;
                    if (Build.VERSION.SDK_INT >= 31) flags |= PendingIntent.FLAG_MUTABLE;
                    session.commit(
                        PendingIntent.getBroadcast(c, sessionId, result, flags).getIntentSender());
                  } catch (Exception e) {
                    abandon(pi, sessionId);
                  } finally {
                    busy = false;
                    done.run();
                  }
                });
          } catch (Exception e) {
            abandon(pi, id);
            main.post(
                () -> {
                  busy = false;
                  done.run();
                  if (home.get() != null)
                    Toast.makeText(c, "Couldn’t install update", Toast.LENGTH_SHORT).show();
                });
          }
        });
    return true;
  }

  static void abandon(PackageInstaller pi, int id) {
    try {
      if (id >= 0) pi.abandonSession(id);
    } catch (Exception ignored) {
    }
  }

  public static class Result extends BroadcastReceiver {
    public void onReceive(Context c, Intent intent) {
      int status =
          intent.getIntExtra(PackageInstaller.EXTRA_STATUS, PackageInstaller.STATUS_FAILURE);
      if (status == PackageInstaller.STATUS_SUCCESS) {
        file(c).delete();
        Nord.prefs(c).edit().remove("confirm").apply();
        return;
      }
      Nord.prefs(c).edit().putBoolean("confirm", true).apply();
      if (status == PackageInstaller.STATUS_PENDING_USER_ACTION) {
        Intent prompt = intent.getParcelableExtra(Intent.EXTRA_INTENT);
        if (home.get() != null && !Tunnel.running && prompt != null)
          home.get().startActivity(prompt);
        else
          abandon(
              c.getPackageManager().getPackageInstaller(),
              intent.getIntExtra(PackageInstaller.EXTRA_SESSION_ID, -1));
      }
      if (home.get() != null) home.get().render();
    }
  }
}
