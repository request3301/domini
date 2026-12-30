package io.domini;

import android.app.*;
import android.content.*;
import android.graphics.*;
import android.graphics.drawable.*;
import android.net.*;
import android.os.*;
import android.text.InputType;
import android.view.*;
import android.widget.*;
import java.net.IDN;
import java.util.*;
import org.json.*;

public class Home extends Activity {
  static final int ink = 0xff173932,
      muted = 0xff526860,
      green = 0xff116750,
      bg = 0xfff3f6f1,
      mint = 0xffd6f1df;
  final Runnable refresh = this::render;
  LinearLayout body;
  SharedPreferences prefs;
  static volatile boolean linking;
  boolean waitingForLink;

  int dp(int n) {
    return Math.round(n * getResources().getDisplayMetrics().density);
  }

  GradientDrawable fill(int color, int radius) {
    GradientDrawable g = new GradientDrawable();
    g.setColor(color);
    g.setCornerRadius(dp(radius));
    return g;
  }

  LinearLayout group(LinearLayout parent, int orientation, int gap) {
    LinearLayout l = new LinearLayout(this);
    l.setOrientation(orientation);
    l.setGravity(Gravity.CENTER_VERTICAL);
    if (parent != null) {
      LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(-1, -2);
      params.topMargin = dp(gap);
      parent.addView(l, params);
    }
    return l;
  }

  TextView label(LinearLayout parent, String text, int size, int color, boolean bold) {
    TextView v = new TextView(this);
    v.setText(text);
    v.setTextColor(color);
    v.setTextSize(size);
    v.setTypeface(Typeface.create(bold ? "sans-serif-medium" : "sans-serif", Typeface.NORMAL));
    v.setGravity(Gravity.CENTER_VERTICAL);
    parent.addView(v);
    return v;
  }

  TextView action(LinearLayout p, String text, Runnable run) {
    TextView v = label(p, text, 15, green, true);
    v.setGravity(Gravity.CENTER);
    v.setMinHeight(dp(48));
    v.setPadding(dp(14), 0, dp(14), 0);
    v.setBackground(
        new RippleDrawable(
            android.content.res.ColorStateList.valueOf(0x22116750), fill(mint, 24), null));
    v.setOnClickListener(x -> run.run());
    return v;
  }

  void grow(View v) {
    v.setLayoutParams(new LinearLayout.LayoutParams(0, -2, 1));
  }

  void note(String text) {
    TextView v = label(body, text, 14, muted, false);
    v.setPadding(0, dp(10), 0, 0);
    v.setLineSpacing(0, 1.12f);
  }

  protected void onCreate(Bundle b) {
    super.onCreate(b);
    getWindow()
        .getDecorView()
        .setSystemUiVisibility(
            View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR | View.SYSTEM_UI_FLAG_LIGHT_NAVIGATION_BAR);
    getWindow().setStatusBarColor(bg);
    getWindow().setNavigationBarColor(bg);
    prefs = Nord.prefs(this);
    Updates.schedule(this);
    ScrollView scroll = new ScrollView(this);
    scroll.setBackgroundColor(bg);
    scroll.setFitsSystemWindows(true);
    body = group(null, 1, 0);
    body.setPadding(dp(22), dp(22), dp(22), dp(40));
    scroll.addView(body);
    setContentView(scroll);
  }

  protected void onResume() {
    super.onResume();
    Tunnel.listeners.add(refresh);
    Updates.home = new java.lang.ref.WeakReference<>(this);
    render();
    Updates.offer(this);
  }

  protected void onPause() {
    if (Updates.home.get() == this) Updates.home.clear();
    Tunnel.listeners.remove(refresh);
    super.onPause();
  }

  Set<String> domains() {
    return new TreeSet<>(prefs.getStringSet("domains", Collections.emptySet()));
  }

  void render() {
    body.removeAllViews();
    boolean active = Tunnel.running, linked = prefs.contains("key");
    LinearLayout header = group(body, 0, 0);
    grow(label(header, "Domini", 29, ink, true));
    if (Build.VERSION.SDK_INT >= 33)
      action(
          header,
          "＋  Quick tile",
          () ->
              getSystemService(StatusBarManager.class)
                  .requestAddTileService(
                      new ComponentName(this, SwitchTile.class),
                      "Domini",
                      Icon.createWithResource(this, R.drawable.route),
                      getMainExecutor(),
                      result -> {}));
    else note("Add Domini from Edit in Quick Settings.");
    LinearLayout panel = group(body, 1, 24);
    panel.setGravity(Gravity.CENTER);
    panel.setPadding(dp(16), dp(24), dp(16), dp(24));
    panel.setBackground(fill(ink, 28));
    ImageButton power = new ImageButton(this);
    power.setImageResource(R.drawable.power);
    power.setColorFilter(ink);
    power.setBackground(
        new RippleDrawable(
            android.content.res.ColorStateList.valueOf(0x33000000),
            fill(active ? 0xff91e6b4 : mint, 50),
            null));
    power.setOnClickListener(v -> toggle());
    String command = active ? (Tunnel.connected ? "Disconnect" : "Cancel") : "Connect";
    power.setContentDescription(command);
    panel.addView(power, dp(88), dp(88));
    TextView title = label(panel, command, 23, Color.WHITE, true);
    title.setGravity(Gravity.CENTER);
    title.setPadding(0, dp(12), 0, dp(4));
    title.setOnClickListener(v -> toggle());
    TextView sub = label(panel, Tunnel.status, 14, mint, false);
    sub.setGravity(Gravity.CENTER);
    LinearLayout provider = group(body, 0, 20);
    provider.setBackground(fill(Color.WHITE, 20));
    provider.setPadding(dp(16), dp(14), dp(12), dp(14));
    LinearLayout details = group(provider, 1, 0);
    grow(details);
    label(details, "NordVPN", 18, ink, true);
    label(details, linked ? "NordLynx" : "Link your account", 14, muted, false);
    if (!active && !linking)
      action(
          provider,
          linked ? "Unlink" : "Link",
          () -> {
            if (!linked) link();
            else
              new AlertDialog.Builder(this)
                  .setTitle("Unlink NordVPN?")
                  .setMessage("Remove the saved key from this device? Your domains will stay.")
                  .setNegativeButton("Cancel", null)
                  .setPositiveButton(
                      "Unlink",
                      (d, w) -> {
                        prefs.edit().remove("key").remove("iv").apply();
                        render();
                      })
                  .show();
          });
    if (linking) label(provider, "Linking…", 14, green, false);
    LinearLayout location = group(body, 0, 10);
    location.setBackground(fill(Color.WHITE, 18));
    location.setPadding(dp(16), dp(8), dp(12), dp(8));
    grow(label(location, "Country", 16, ink, true));
    String country = prefs.getString("location", "Automatic");
    TextView selection =
        active
            ? label(location, country, 15, muted, false)
            : action(location, country + "  ⌄", this::chooseCountry);
    selection.setMaxWidth(getResources().getDisplayMetrics().widthPixels / 2);

    LinearLayout row = group(body, 0, 24);
    grow(label(row, "VPN domains", 20, ink, true));
    if (!active) action(row, "＋  Add", this::add);
    note("Listed domains and their subdomains use NordVPN. Other connections go direct.");
    if (active) note("Disconnect to edit domains.");
    for (String host : domains()) {
      LinearLayout item = group(body, 0, 10);
      item.setBackground(fill(Color.WHITE, 16));
      item.setPadding(dp(14), dp(6), dp(8), dp(6));
      TextView name = label(item, host, 16, ink, true);
      name.setMinHeight(dp(42));
      grow(name);
      if (!active)
        action(
                item,
                "×",
                () -> {
                  Set<String> set = domains();
                  set.remove(host);
                  save(set);
                })
            .setContentDescription("Remove " + host);
    }
    note(
        "System DNS goes through NordVPN. Private DNS, browser DNS and cached addresses can bypass"
            + " rules.");
    if (!active && Updates.available(this))
      action(body, "Install update", () -> Updates.request(this));
  }

  void chooseCountry() {
    TreeMap<String, Integer> choices = new TreeMap<>();
    AlertDialog loading = new AlertDialog.Builder(this).setMessage("Loading countries…").show();
    new Thread(
            () -> {
              try {
                JSONArray list = new JSONArray(Nord.request("servers/countries", null));
                for (int i = 0; i < list.length(); i++) {
                  JSONObject country = list.getJSONObject(i);
                  if (country.optInt("serverCount") > 0)
                    choices.put(country.getString("name"), country.getInt("id"));
                }
              } catch (Exception ignored) {
              }
              runOnUiThread(
                  () -> {
                    if (isDestroyed() || !loading.isShowing()) return;
                    loading.dismiss();
                    if (choices.isEmpty())
                      Toast.makeText(
                              this,
                              "Couldn’t load countries. Check your connection.",
                              Toast.LENGTH_LONG)
                          .show();
                    ArrayList<String> names = new ArrayList<>(choices.keySet());
                    names.add(0, "Automatic");
                    new AlertDialog.Builder(this)
                        .setTitle("Server country")
                        .setSingleChoiceItems(
                            names.toArray(new String[0]),
                            names.indexOf(prefs.getString("location", "Automatic")),
                            (d, i) -> {
                              d.dismiss();
                              if (Tunnel.running) return;
                              prefs
                                  .edit()
                                  .putString("location", names.get(i))
                                  .putInt("country", i == 0 ? 0 : choices.get(names.get(i)))
                                  .apply();
                              render();
                            })
                        .show();
                  });
            })
        .start();
  }

  void toggle() {
    if (Tunnel.running) {
      Tunnel.toggle(this);
      return;
    }
    if (linking) return;
    if (!prefs.contains("key")) {
      link();
      return;
    }
    if (domains().isEmpty()) {
      waitingForLink = true;
      add();
      return;
    }
    Intent i = VpnService.prepare(this);
    if (i != null) startActivityForResult(i, 1);
    else Tunnel.toggle(this);
  }

  protected void onActivityResult(int request, int result, Intent data) {
    super.onActivityResult(request, result, data);
    if (request == 1 && result == RESULT_OK && !Tunnel.running && Tunnel.configured(this))
      Tunnel.toggle(this);
  }

  void save(Set<String> set) {
    prefs.edit().putStringSet("domains", set).apply();
    render();
  }

  View wrap(View v) {
    LinearLayout l = group(null, 1, 0);
    l.setPadding(dp(22), dp(12), dp(22), 0);
    l.addView(v, -1, -2);
    return l;
  }

  EditText field(String hint, boolean secret) {
    EditText v = new EditText(this);
    v.setHint(hint);
    v.setSingleLine();
    v.setSaveEnabled(false);
    v.setImportantForAutofill(View.IMPORTANT_FOR_AUTOFILL_NO);
    v.setInputType(
        InputType.TYPE_CLASS_TEXT
            | (secret
                ? InputType.TYPE_TEXT_VARIATION_PASSWORD
                : InputType.TYPE_TEXT_VARIATION_URI));
    return v;
  }

  void add() {
    EditText v = field("example.com", false);
    AlertDialog dialog =
        new AlertDialog.Builder(this)
            .setTitle("Add a domain")
            .setView(wrap(v))
            .setNegativeButton("Cancel", null)
            .setPositiveButton("Add", null)
            .show();
    dialog.setOnCancelListener(d -> waitingForLink = false);
    dialog
        .getButton(-2)
        .setOnClickListener(
            x -> {
              waitingForLink = false;
              dialog.dismiss();
            });
    dialog
        .getButton(-1)
        .setOnClickListener(
            x -> {
              try {
                String host =
                    IDN.toASCII(
                            v.getText()
                                .toString()
                                .trim()
                                .replaceFirst("^\\*\\.", "")
                                .replaceFirst("\\.$", ""),
                            IDN.USE_STD3_ASCII_RULES)
                        .toLowerCase(Locale.ROOT);
                if (host.length() > 253 || !host.matches(".*\\.[a-z][a-z0-9-]+"))
                  throw new IllegalArgumentException();
                Set<String> set = domains();
                if (Tunnel.running) {
                  dialog.dismiss();
                  return;
                }
                set.add(host);
                save(set);
                dialog.dismiss();
                if (waitingForLink) {
                  waitingForLink = false;
                  toggle();
                }
              } catch (IllegalArgumentException ex) {
                v.setError("Enter a domain without a path or protocol");
              }
            });
  }

  void link() {
    EditText v = field("Access token", true);
    AlertDialog dialog =
        new AlertDialog.Builder(this)
            .setTitle("Link NordVPN")
            .setMessage(
                "In Nord Account, open NordVPN → Advanced settings → Get access token. Domini sends"
                    + " it only to NordVPN and saves just the encrypted NordLynx key. This uses an"
                    + " unofficial integration.")
            .setView(wrap(v))
            .setNeutralButton("Nord Account", null)
            .setPositiveButton("Paste and connect", null)
            .show();
    dialog.getWindow().addFlags(WindowManager.LayoutParams.FLAG_SECURE);
    dialog
        .getButton(-3)
        .setOnClickListener(
            x ->
                startActivity(
                    new Intent(
                        Intent.ACTION_VIEW,
                        Uri.parse("https://my.nordaccount.com/dashboard/nordvpn"))));
    dialog
        .getButton(-1)
        .setOnClickListener(
            x -> {
              if (v.length() == 0) {
                ClipData clip = getSystemService(ClipboardManager.class).getPrimaryClip();
                if (clip != null && clip.getItemCount() > 0) v.setText(clip.getItemAt(0).getText());
              }
              String token = v.getText().toString().trim();
              if (!token.matches("[A-Fa-f0-9]{64}")) {
                v.setError("Paste your token");
                return;
              }
              v.setText("");
              dialog.dismiss();
              linking = true;
              render();
              new Thread(
                      () -> {
                        try {
                          Nord.link(this, token);
                        } catch (Exception e) {
                          runOnUiThread(
                              () ->
                                  Toast.makeText(
                                          getApplicationContext(),
                                          "Link failed. Check your token and network.",
                                          Toast.LENGTH_LONG)
                                      .show());
                        } finally {
                          runOnUiThread(
                              () -> {
                                linking = false;
                                for (Runnable listener : new HashSet<>(Tunnel.listeners))
                                  listener.run();
                                if (Updates.home.get() == this
                                    && prefs.contains("key")
                                    && !Tunnel.running) toggle();
                              });
                        }
                      })
                  .start();
            });
  }
}
