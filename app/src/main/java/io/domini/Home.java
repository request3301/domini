package io.domini;

import android.app.*;
import android.content.*;
import android.content.res.ColorStateList;
import android.graphics.*;
import android.graphics.drawable.*;
import android.net.*;
import android.os.*;
import android.text.InputType;
import android.view.*;
import android.view.inputmethod.*;
import android.widget.*;
import java.util.*;
import org.json.*;

public class Home extends Activity {
  static final int gold = 0xffffcd16,
      bg = 0xff0b0d0e,
      white = 0xfff6f6f5,
      muted = 0xffa5aaaf,
      panel = 0xff1a1d1f,
      line = 0xff303336;
  final Runnable refresh = this::render;
  private final QrTransfer qr = new QrTransfer(this);
  private ScrollView scroll;
  private LinearLayout body;
  private SharedPreferences prefs;
  private static boolean linking;
  private static String linkError;
  private EditText token;
  private String page = "";

  private boolean linked() {
    return prefs.contains("key");
  }

  int dp(int size) {
    return Math.round(size * getResources().getDisplayMetrics().density);
  }

  GradientDrawable fill(int color, int radius) {
    GradientDrawable g = new GradientDrawable();
    g.setColor(color);
    g.setCornerRadius(dp(radius));
    return g;
  }

  void clickable(View v, int color, int radius, Runnable run) {
    v.setBackground(
        new RippleDrawable(ColorStateList.valueOf(0x337F8387), fill(color, radius), null));
    v.setOnClickListener(x -> run.run());
  }

  LinearLayout row(LinearLayout parent, int top) {
    LinearLayout r = new LinearLayout(this);
    r.setGravity(Gravity.CENTER_VERTICAL);
    LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(-1, -2);
    params.topMargin = dp(top);
    parent.addView(r, params);
    return r;
  }

  TextView label(LinearLayout parent, String text, int size, int color, boolean bold) {
    TextView v = new TextView(this);
    v.setText(text);
    v.setTextColor(color);
    v.setTextSize(size);
    v.setTypeface(Typeface.create(bold ? "sans-serif-medium" : "sans-serif", Typeface.NORMAL));
    v.setGravity(Gravity.CENTER_VERTICAL);
    v.setLineSpacing(dp(2), 1);
    parent.addView(v);
    return v;
  }

  void grow(View v) {
    v.setLayoutParams(new LinearLayout.LayoutParams(0, -2, 1));
  }

  void space(int height) {
    body.addView(new Space(this), 1, dp(height));
  }

  void flex() {
    body.addView(new Space(this), new LinearLayout.LayoutParams(1, 0, 1));
  }

  ImageView icon(LinearLayout parent, int res, int size, int color) {
    ImageView v = new ImageView(this);
    v.setImageResource(res);
    if (color != 0) v.setColorFilter(color);
    parent.addView(v, dp(size), dp(size));
    return v;
  }

  void tool(LinearLayout parent, int res, String name, Runnable run) {
    ImageView v = icon(parent, res, 48, white);
    v.setPadding(dp(12), dp(12), dp(12), dp(12));
    v.setContentDescription(name);
    clickable(v, Color.TRANSPARENT, 24, run);
  }

  void heading(String text) {
    TextView title = label(body, text, 32, white, true);
    title.setLetterSpacing(-0.035f);
    title.setAccessibilityHeading(true);
  }

  void note(String text) {
    space(8);
    label(body, text, 15, muted, false);
  }

  TextView button(String title, boolean primary, Runnable run) {
    TextView v = label(body, title, 16, primary ? bg : white, true);
    v.setGravity(Gravity.CENTER);
    v.setMinHeight(dp(56));
    v.setPadding(dp(14), dp(6), dp(14), dp(6));
    clickable(v, primary ? gold : panel, 16, run);
    return v;
  }

  void toast(String message) {
    Toast.makeText(this, message, Toast.LENGTH_LONG).show();
  }

  protected void onCreate(Bundle b) {
    super.onCreate(b);
    prefs = Nord.prefs(this);
    Updates.schedule(this);
    scroll = new ScrollView(this);
    scroll.setFitsSystemWindows(true);
    scroll.setFillViewport(true);
    body = new LinearLayout(this);
    body.setOrientation(LinearLayout.VERTICAL);
    int inset = Math.max(dp(24), (getResources().getDisplayMetrics().widthPixels - dp(440)) / 2);
    body.setPadding(inset, dp(16), inset, dp(28));
    scroll.addView(body);
    setContentView(scroll);
  }

  protected void onResume() {
    super.onResume();
    Tunnel.listeners.add(refresh);
    Updates.home = new java.lang.ref.WeakReference<>(this);
    render();
    if (linked() && prefs.getBoolean("connectAfterLink", false)) {
      prefs.edit().remove("connectAfterLink").apply();
      if (!Tunnel.running) toggle();
    } else Updates.offer(this);
  }

  protected void onPause() {
    qr.close();
    if (Updates.home.get() == this) Updates.home.clear();
    Tunnel.listeners.remove(refresh);
    super.onPause();
  }

  @Override
  public void onBackPressed() {
    if (!linked() && prefs.getBoolean("guide", false) && !linking) {
      prefs.edit().remove("guide").apply();
      linkError = null;
      render();
    } else super.onBackPressed();
  }

  void render() {
    String next = linked() ? "main" : prefs.getBoolean("guide", false) ? "guide" : "provider";
    if (next.equals("guide") && page.equals(next) && token != null && !linking && linkError == null)
      return;
    if (!next.equals(page)) scroll.scrollTo(0, 0);
    page = next;
    body.removeAllViews();
    token = null;
    if (page.equals("guide")) getWindow().addFlags(WindowManager.LayoutParams.FLAG_SECURE);
    else getWindow().clearFlags(WindowManager.LayoutParams.FLAG_SECURE);
    switch (page) {
      case "provider":
        providers();
        break;
      case "guide":
        guide();
        break;
      default:
        dashboard();
    }
  }

  void progress(boolean second) {
    LinearLayout r = row(body, 0);
    r.setMinimumHeight(dp(48));
    if (second) tool(r, R.drawable.back, "Back", this::onBackPressed);
    grow(newSpacer(r));
    for (int i = 1; i <= 2; i++) {
      View bar = new View(this);
      bar.setBackground(fill(i == 1 || second ? gold : line, 2));
      r.addView(bar, dp(28), dp(4));
      if (i == 1) r.addView(new Space(this), dp(5), 1);
    }
  }

  Space newSpacer(LinearLayout parent) {
    Space s = new Space(this);
    parent.addView(s);
    return s;
  }

  void providers() {
    progress(false);
    flex();
    ImageView globe = new ImageView(this);
    globe.setImageResource(R.drawable.network);
    body.addView(globe, -1, dp(214));
    space(40);
    heading("Choose a provider");
    note("Use your VPN subscription for ChatGPT and other OpenAI services.");
    space(28);
    LinearLayout item = row(body, 0);
    item.setPadding(dp(18), dp(20), dp(18), dp(20));
    icon(item, R.drawable.nord, 40, 0);
    TextView name = label(item, "NordVPN", 19, white, true);
    name.setPadding(dp(14), 0, 0, 0);
    grow(name);
    icon(item, R.drawable.next, 24, gold);
    clickable(
        item,
        panel,
        20,
        () -> {
          prefs.edit().putBoolean("guide", true).apply();
          render();
        });
    space(12);
    button(linking ? "Importing…" : "Scan QR code", false, qr::requestScan).setEnabled(!linking);
    item.setEnabled(!linking);
    flex();
    space(12);
  }

  void step(String number, String text) {
    LinearLayout r = row(body, 18);
    TextView badge = label(r, number, 14, gold, true);
    badge.setGravity(Gravity.CENTER);
    badge.setBackground(fill(0xff302a12, 16));
    badge.setLayoutParams(new LinearLayout.LayoutParams(dp(30), dp(30)));
    TextView detail = label(r, text, 15, white, false);
    detail.setPadding(dp(14), 0, 0, 0);
    grow(detail);
  }

  void guide() {
    progress(true);
    space(20);
    heading("Link NordVPN");
    step("1", "Sign in to Nord Account and select NordVPN.");
    step("2", "Under Advanced settings, choose Get access token and verify your email.");
    step("3", "Generate a temporary token, copy it and return here.");
    space(20);
    TextView open =
        button(
            "Open Nord Account",
            false,
            () -> {
              try {
                startActivity(
                    new Intent(
                        Intent.ACTION_VIEW,
                        Uri.parse("https://my.nordaccount.com/dashboard/nordvpn")));
              } catch (ActivityNotFoundException e) {
                toast("Open my.nordaccount.com in a browser.");
              }
            });
    open.setCompoundDrawablesWithIntrinsicBounds(0, 0, R.drawable.external, 0);
    open.setPadding(dp(40), 0, dp(16), 0);
    space(28);
    label(body, "Access token", 14, white, true);
    LinearLayout input = row(body, 8);
    input.setBackground(fill(panel, 14));
    input.setMinimumHeight(dp(56));
    token = new EditText(this);
    token.setHint("Paste your token");
    token.setHintTextColor(muted);
    token.setSingleLine();
    token.setTextSize(16);
    token.setTextColor(white);
    token.setBackground(null);
    token.setPadding(dp(16), dp(12), 0, dp(12));
    token.setSaveEnabled(false);
    token.setImportantForAutofill(View.IMPORTANT_FOR_AUTOFILL_NO);
    token.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_PASSWORD);
    token.setImeOptions(EditorInfo.IME_ACTION_DONE | EditorInfo.IME_FLAG_NO_PERSONALIZED_LEARNING);
    token.setOnEditorActionListener(
        (v, id, event) -> {
          if (id != EditorInfo.IME_ACTION_DONE) return false;
          link();
          return true;
        });
    input.addView(token);
    grow(token);
    TextView paste = label(input, "Paste", 15, gold, true);
    paste.setPadding(dp(16), 0, dp(16), 0);
    paste.setMinHeight(dp(48));
    clickable(
        paste,
        Color.TRANSPARENT,
        12,
        () -> {
          ClipData clip = getSystemService(ClipboardManager.class).getPrimaryClip();
          if (clip == null || clip.getItemCount() == 0 || clip.getItemAt(0).getText() == null) {
            toast("Copy your token from Nord Account first.");
            return;
          }
          token.setText(clip.getItemAt(0).getText().toString().trim());
          token.setSelection(token.length());
        });
    if (linkError != null) {
      space(8);
      label(body, linkError, 14, 0xffff988b, false);
    }
    LinearLayout privacy = row(body, 12);
    icon(privacy, R.drawable.lock, 16, muted);
    TextView explanation =
        label(
            privacy,
            "Only NordVPN receives your token. This unofficial integration saves an encrypted VPN"
                + " key on your device.",
            13,
            muted,
            false);
    explanation.setPadding(dp(10), 0, 0, 0);
    grow(explanation);
    flex();
    space(24);
    TextView submit = button(linking ? "Linking…" : "Connect", true, this::link);
    if (linking) {
      submit.setEnabled(false);
      token.setEnabled(false);
      paste.setEnabled(false);
      open.setEnabled(false);
    }
  }

  void link() {
    if (linking || token == null) return;
    String value = token.getText().toString().trim();
    if (!value.matches("[A-Fa-f0-9]{64}")) {
      token.setError("Enter the 64-character access token from Nord Account.");
      token.requestFocus();
      return;
    }
    getSystemService(InputMethodManager.class).hideSoftInputFromWindow(token.getWindowToken(), 0);
    token.setText("");
    finishLink(value, null);
  }

  void importKey(byte[] key) {
    if (linked() || linking) return;
    finishLink(null, key);
  }

  private void finishLink(String value, byte[] key) {
    linkError = null;
    linking = true;
    render();
    Context app = getApplicationContext();
    new Thread(
            () -> {
              String error = null;
              try {
                if (key == null) Nord.link(app, value);
                else Nord.saveKey(app, key);
              } catch (java.io.FileNotFoundException e) {
                error = "Check your token or generate a new one in Nord Account.";
              } catch (Exception e) {
                error =
                    "Couldn’t link NordVPN. Check your internet connection and token, then try"
                        + " again.";
              }
              if (key != null) {
                Arrays.fill(key, (byte) 0);
                if (error != null) error = "Couldn’t save the VPN key. Try scanning again.";
              }
              String result = error;
              runOnUiThread(
                  () -> {
                    linking = false;
                    linkError = result;
                    Home current = Updates.home.get();
                    if (current == null) return;
                    current.render();
                    if (key != null && result != null) current.toast(result);
                    if (result == null && !Tunnel.running) {
                      current.prefs.edit().remove("connectAfterLink").apply();
                      current.toggle();
                    }
                  });
            })
        .start();
  }

  void dashboard() {
    space(72);
    boolean active = Tunnel.running, connected = Tunnel.connected;
    LinearLayout center = row(body, 0);
    center.setOrientation(LinearLayout.VERTICAL);
    center.setGravity(Gravity.CENTER);
    FrameLayout halo = new FrameLayout(this);
    GradientDrawable ring = fill(connected ? 0xff241f0f : 0xff111315, 104);
    ring.setStroke(dp(1), connected ? 0xff58491a : line);
    halo.setBackground(ring);
    center.addView(halo, dp(196), dp(196));
    ImageButton power = new ImageButton(this);
    power.setImageResource(R.drawable.power);
    power.setColorFilter(connected ? bg : gold);
    power.setScaleType(ImageView.ScaleType.FIT_CENTER);
    power.setPadding(dp(42), dp(42), dp(42), dp(42));
    clickable(power, connected ? gold : 0xff232629, 84, this::toggle);
    power.setContentDescription(active ? (connected ? "Disconnect" : "Cancel") : "Connect");
    halo.addView(power, new FrameLayout.LayoutParams(dp(154), dp(154), Gravity.CENTER));
    String state = connected ? "Connected" : active ? "Connecting…" : "Disconnected";
    TextView status = label(center, state, 30, white, true);
    status.setGravity(Gravity.CENTER);
    status.setPadding(0, dp(28), 0, 0);
    status.setLetterSpacing(-0.035f);
    status.setAccessibilityLiveRegion(View.ACCESSIBILITY_LIVE_REGION_POLITE);
    String subtitle =
        connected
            ? Tunnel.status.replace("Connected · ", "")
            : active
                ? "Tap to cancel"
                : Tunnel.status.equals("Disconnected") ? "Tap to connect" : Tunnel.status;

    TextView detail = label(center, subtitle, 16, muted, false);
    detail.setPadding(0, dp(6), 0, 0);
    detail.setGravity(Gravity.CENTER);
    space(72);
    setting(R.drawable.nord, "Provider", "NordVPN", this::changeProvider);
    divide();
    setting(
        R.drawable.globe,
        "Location",
        prefs.getString("location", "Automatic"),
        active ? () -> toast("Disconnect to change location.") : this::chooseCountry);
    space(32);
    preferences();
  }

  void divide() {
    View bar = new View(this);
    bar.setBackgroundColor(line);
    body.addView(bar, -1, dp(1));
  }

  LinearLayout setting(int image, String name, String value, Runnable run) {
    LinearLayout item = row(body, 0);
    item.setMinimumHeight(dp(68));
    item.setPadding(0, dp(6), 0, dp(6));
    if (image != 0) icon(item, image, 24, image == R.drawable.nord ? 0 : muted);
    TextView title = label(item, name, 16, white, true);
    if (image != 0) title.setPadding(dp(12), 0, 0, 0);
    grow(title);
    if (value != null) {
      TextView right = label(item, value, 15, muted, false);
      right.setMaxWidth(getResources().getDisplayMetrics().widthPixels / 2);
      right.setGravity(Gravity.END | Gravity.CENTER_VERTICAL);
    }
    if (run != null) {
      icon(item, R.drawable.chevron, 20, muted);
      clickable(item, Color.TRANSPARENT, 12, run);
    }
    return item;
  }

  void preferences() {
    setting(0, "Show QR code", null, qr::requestExport);
    divide();
    setting(0, "Quick Settings tile", null, this::addTile);
    divide();
    LinearLayout item = setting(0, "Automatic updates", null, null);
    Switch auto = new Switch(this);
    auto.setChecked(Updates.enabled(this));
    auto.setContentDescription("Automatic updates");
    auto.setOnCheckedChangeListener((v, on) -> Updates.setEnabled(this, on));
    item.addView(auto);
    item.setOnClickListener(v -> auto.toggle());
    divide();
    setting(
        0,
        Updates.checking ? "Checking for updates…" : "Check for updates",
        null,
        Updates.checking ? null : () -> Updates.checkNow(this));
    if (Updates.available(this)) {
      if (Tunnel.running) note("Update ready. Disconnect to install.");
      else button("Install update", true, () -> Updates.request(this));
    }
    divide();
    String version = "";
    try {
      version = getPackageManager().getPackageInfo(getPackageName(), 0).versionName;
    } catch (android.content.pm.PackageManager.NameNotFoundException ignored) {
    }
    setting(
        0,
        "About",
        version,
        () ->
            new AlertDialog.Builder(this)
                .setTitle("About Domini")
                .setMessage(
                    "OpenAI services and their subdomains use the VPN. Other connections go direct."
                        + " System DNS uses NordVPN. Private DNS, browser DNS and cached addresses"
                        + " can bypass routing.\n\n"
                        + "Domini is an independent client and uses an unofficial NordVPN"
                        + " integration.")
                .setPositiveButton("OK", null)
                .show());
  }

  void changeProvider() {
    if (Tunnel.running) {
      toast("Disconnect before changing providers.");
      return;
    }
    new AlertDialog.Builder(this)
        .setTitle("Unlink NordVPN?")
        .setMessage(
            "This removes your saved VPN key. NordVPN is the only supported provider right now.")
        .setNegativeButton("Cancel", null)
        .setPositiveButton(
            "Unlink",
            (d, w) -> {
              if (Tunnel.running) return;
              prefs
                  .edit()
                  .remove("key")
                  .remove("iv")
                  .remove("guide")
                  .remove("location")
                  .remove("country")
                  .remove("connectAfterLink")
                  .apply();
              linkError = null;
              Tunnel.update("Disconnected");
            })
        .show();
  }

  void addTile() {
    if (Build.VERSION.SDK_INT >= 33) {
      getSystemService(StatusBarManager.class)
          .requestAddTileService(
              new ComponentName(this, SwitchTile.class),
              "Domini",
              Icon.createWithResource(this, R.drawable.route),
              getMainExecutor(),
              result -> {
                if (result == StatusBarManager.TILE_ADD_REQUEST_RESULT_TILE_ALREADY_ADDED)
                  toast("Domini is already in Quick Settings.");
                else if (result < 0) tileHelp();
              });
    } else tileHelp();
  }

  void tileHelp() {
    new AlertDialog.Builder(this)
        .setTitle("Add the Quick Settings tile")
        .setMessage(
            "Swipe down twice from the top of your screen. Tap Edit, then drag Domini into your"
                + " active tiles.")
        .setPositiveButton("OK", null)
        .show();
  }

  void toggle() {
    if (Tunnel.running) {
      Tunnel.toggle(this);
      return;
    }

    Intent i = VpnService.prepare(this);
    if (i != null) startActivityForResult(i, 1);
    else Tunnel.toggle(this);
  }

  protected void onActivityResult(int request, int result, Intent data) {
    super.onActivityResult(request, result, data);
    if (request == QrTransfer.UNLOCK && result == RESULT_OK && linked()) qr.display();
    if (request == 1 && result == RESULT_OK && !Tunnel.running && Tunnel.configured(this))
      Tunnel.toggle(this);
    else if (request == 1) toast("Approve Android’s VPN request to connect.");
  }

  @Override
  public void onRequestPermissionsResult(int request, String[] permissions, int[] results) {
    super.onRequestPermissionsResult(request, permissions, results);
    if (request != QrTransfer.CAMERA || linked()) return;
    if (results.length > 0 && results[0] == android.content.pm.PackageManager.PERMISSION_GRANTED)
      qr.scan();
    else toast("Allow camera access to scan, or choose NordVPN to use a token.");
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
}
