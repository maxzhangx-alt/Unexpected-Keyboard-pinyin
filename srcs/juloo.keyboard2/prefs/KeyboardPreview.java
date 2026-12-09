package juloo.keyboard2.prefs;

import android.content.Context;
import android.content.SharedPreferences;
import android.content.res.TypedArray;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.view.ContextThemeWrapper;
import android.view.View;
import java.util.List;
import java.util.Map;
import java.util.Set;
import juloo.keyboard2.Config;
import juloo.keyboard2.Keyboard2View;
import juloo.keyboard2.KeyboardData;
import juloo.keyboard2.R;

/** Draw the keyboard as it would look with some settings, for the theme and
    key style pickers. */
public final class KeyboardPreview
{
  /** Number of rows shown, taken from the bottom of the layout. */
  static final int ROWS = 2;

  /** Render the keyboard with [prefs], with [key] set to [value] if [key] is
      not null. The result is [out_width] pixels wide. */
  public static Bitmap render(Context ctx, SharedPreferences prefs, String key,
      String value, int out_width)
  {
    if (key != null)
      prefs = new OverridePrefs(prefs, key, value);
    Config config = Config.for_preview(prefs, ctx.getResources());
    Context themed = new ContextThemeWrapper(ctx, config.theme);
    Keyboard2View v = new Keyboard2View(themed, config);
    v.setKeyboard(layout(ctx, prefs));
    int w = ctx.getResources().getDisplayMetrics().widthPixels;
    v.measure(View.MeasureSpec.makeMeasureSpec(w, View.MeasureSpec.EXACTLY),
        View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED));
    int h = Math.max(1, v.getMeasuredHeight());
    v.layout(0, 0, w, h);
    Bitmap full = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888);
    Canvas canvas = new Canvas(full);
    TypedArray a = themed.obtainStyledAttributes(new int[]{ R.attr.colorKeyboard });
    canvas.drawColor(a.getColor(0, 0xff808080));
    a.recycle();
    v.draw(canvas);
    if (out_width <= 0 || out_width >= w)
      return full;
    Bitmap scaled = Bitmap.createScaledBitmap(full, out_width,
        Math.max(1, h * out_width / w), true);
    full.recycle();
    return scaled;
  }

  /** The last rows of the user's first layout. */
  static KeyboardData layout(Context ctx, SharedPreferences prefs)
  {
    KeyboardData kw = null;
    try
    {
      for (KeyboardData l :
          LayoutsPreference.load_from_preferences(ctx.getResources(), prefs))
        if (l != null) { kw = l; break; }
    }
    catch (Exception e) {}
    if (kw == null)
      kw = KeyboardData.load(ctx.getResources(), R.xml.latn_qwerty_pinyin);
    List<KeyboardData.Row> rows = kw.rows;
    int n = rows.size();
    return kw.with_rows(rows.subList(Math.max(0, n - ROWS), n));
  }

  /** [prefs] with one value replaced. */
  static final class OverridePrefs implements SharedPreferences
  {
    final SharedPreferences _p;
    final String _key;
    final String _value;

    OverridePrefs(SharedPreferences p, String key, String value)
    {
      _p = p; _key = key; _value = value;
    }

    public Map<String, ?> getAll() { return _p.getAll(); }
    public String getString(String k, String def)
    {
      return k.equals(_key) ? _value : _p.getString(k, def);
    }
    public Set<String> getStringSet(String k, Set<String> def) { return _p.getStringSet(k, def); }
    public int getInt(String k, int def) { return _p.getInt(k, def); }
    public long getLong(String k, long def) { return _p.getLong(k, def); }
    public float getFloat(String k, float def) { return _p.getFloat(k, def); }
    public boolean getBoolean(String k, boolean def) { return _p.getBoolean(k, def); }
    public boolean contains(String k) { return k.equals(_key) || _p.contains(k); }
    public Editor edit() { return _p.edit(); }
    public void registerOnSharedPreferenceChangeListener(OnSharedPreferenceChangeListener l) {}
    public void unregisterOnSharedPreferenceChangeListener(OnSharedPreferenceChangeListener l) {}
  }
}
