package io.domini;

import android.content.Intent;
import android.net.VpnService;
import android.os.Build;
import android.service.quicksettings.*;

public class SwitchTile extends TileService {
  final Runnable refresh =
      () -> {
        Tile t = getQsTile();
        if (t == null) return;
        t.setState(Tunnel.running ? Tile.STATE_ACTIVE : Tile.STATE_INACTIVE);
        t.setSubtitle(Tunnel.connected ? Tunnel.status.replace("Connected · ", "") : Tunnel.status);
        t.updateTile();
      };

  public void onStartListening() {
    Tunnel.listeners.add(refresh);
    refresh.run();
  }

  public void onStopListening() {
    Tunnel.listeners.remove(refresh);
  }

  // Android 10–13 only provide the Intent overload.
  @android.annotation.SuppressLint("StartActivityAndCollapseDeprecated")
  public void onClick() {
    if (Tunnel.running || (Tunnel.configured(this) && VpnService.prepare(this) == null)) {
      Tunnel.toggle(this);
    } else if (Build.VERSION.SDK_INT >= 34) startActivityAndCollapse(Tunnel.home(this));
    else
      startActivityAndCollapse(
          new Intent(this, Home.class).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
  }
}
