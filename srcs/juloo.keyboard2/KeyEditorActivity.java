package juloo.keyboard2;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.DialogInterface;
import android.content.SharedPreferences;
import android.graphics.Typeface;
import android.os.Bundle;
import android.preference.PreferenceManager;
import android.text.InputType;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.AdapterView;
import android.widget.ArrayAdapter;
import android.widget.Button;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.Spinner;
import android.widget.TextView;
import java.util.ArrayList;
import java.util.List;
import juloo.keyboard2.prefs.LayoutsPreference;

/** Edit the 9 values of any key of the user's layouts. The changes are
    stored as [KeyOverrides]. */
public class KeyEditorActivity extends Activity
{
  /** Position of the key values in the edit dialog, see [KeyboardData.Key]:
      1 7 2 / 5 0 6 / 3 8 4 */
  static final int[] GRID = { 1, 7, 2, 5, 0, 6, 3, 8, 4 };

  SharedPreferences _prefs;
  KeyOverrides _overrides;
  List<KeyboardData> _layouts = new ArrayList<KeyboardData>();
  KeyboardData _layout = null; // Without the overrides
  /** Name under which the changes are stored, [_layout.name] or
      [KeyOverrides.BOTTOM_ROW]. */
  String _layout_name = null;
  LinearLayout _keyboard;
  Typeface _key_font;

  @Override
  public void onCreate(Bundle savedInstanceState)
  {
    super.onCreate(savedInstanceState);
    try
    {
      _prefs = PreferenceManager.getDefaultSharedPreferences(this);
    }
    catch (Exception e) { finish(); return; } // Device locked
    _overrides = KeyOverrides.load(_prefs);
    _key_font = Theme.getKeyFont(this);
    for (KeyboardData kw :
        LayoutsPreference.load_from_preferences(getResources(), _prefs))
      if (kw != null && kw.name != null)
        _layouts.add(kw);
    int pad = dp(12);
    LinearLayout root = new LinearLayout(this);
    root.setOrientation(LinearLayout.VERTICAL);
    root.setPadding(pad, pad, pad, pad);
    TextView help = new TextView(this);
    help.setText(R.string.key_editor_help);
    root.addView(help);
    if (_layouts.isEmpty())
    {
      TextView none = new TextView(this);
      none.setText(R.string.key_editor_no_layout);
      root.addView(none);
      setContentView(root);
      return;
    }
    ArrayList<String> names = new ArrayList<String>();
    for (KeyboardData kw : _layouts)
      names.add(kw.name);
    KeyboardData.Row bottom = null;
    try { bottom = KeyboardData.load_row(getResources(), R.xml.bottom_row); }
    catch (Exception e) {}
    final KeyboardData bottom_kw = (bottom == null) ? null
      : _layouts.get(0).with_rows(java.util.Collections.singletonList(bottom));
    if (bottom_kw != null)
      names.add(getString(R.string.key_editor_bottom_row));
    Spinner spinner = new Spinner(this);
    spinner.setAdapter(new ArrayAdapter<String>(this,
          android.R.layout.simple_spinner_dropdown_item, names));
    spinner.setOnItemSelectedListener(new AdapterView.OnItemSelectedListener() {
      public void onItemSelected(AdapterView<?> p, View v, int pos, long id)
      {
        if (pos < _layouts.size())
        {
          _layout = _layouts.get(pos);
          _layout_name = _layout.name;
        }
        else
        {
          _layout = bottom_kw;
          _layout_name = KeyOverrides.BOTTOM_ROW;
        }
        refresh_keyboard();
      }
      public void onNothingSelected(AdapterView<?> p) {}
    });
    root.addView(spinner);
    _keyboard = new LinearLayout(this);
    _keyboard.setOrientation(LinearLayout.VERTICAL);
    root.addView(_keyboard);
    Button reset_all = new Button(this);
    reset_all.setText(R.string.key_editor_reset_layout);
    reset_all.setOnClickListener(new View.OnClickListener() {
      public void onClick(View v)
      {
        if (_layout == null)
          return;
        _overrides.reset(_layout_name);
        save();
      }
    });
    root.addView(reset_all);
    ScrollView scroll = new ScrollView(this);
    scroll.addView(root);
    setContentView(scroll);
  }

  int dp(float v)
  {
    return (int)TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, v,
        getResources().getDisplayMetrics());
  }

  /** Draw the layout as rows of buttons. */
  void refresh_keyboard()
  {
    _keyboard.removeAllViews();
    if (_layout == null)
      return;
    KeyboardData kw = _layout.with_rows(
        _overrides.apply_rows(_layout_name, _layout.rows));
    for (int r = 0; r < kw.rows.size(); r++)
    {
      KeyboardData.Row row = kw.rows.get(r);
      LinearLayout line = new LinearLayout(this);
      line.setOrientation(LinearLayout.HORIZONTAL);
      line.setWeightSum(kw.keysWidth);
      for (int c = 0; c < row.keys.size(); c++)
      {
        final KeyboardData.Key k = row.keys.get(c);
        if (k.shift > 0f)
          line.addView(new View(this), new LinearLayout.LayoutParams(0, 1,
                k.shift));
        Button b = new Button(this);
        b.setAllCaps(false);
        b.setPadding(0, 0, 0, 0);
        b.setMinWidth(0);
        b.setMinimumWidth(0);
        KeyValue center = k.getKeyValue(0);
        b.setText(center == null ? "" : center.getString());
        if (center != null && center.hasFlagsAny(KeyValue.FLAG_KEY_FONT))
          b.setTypeface(_key_font);
        boolean changed = _overrides.get(_layout_name, r, c) != null;
        b.setTypeface(b.getTypeface(), changed ? Typeface.BOLD : Typeface.NORMAL);
        if (changed)
          b.setTextColor(0xff1a73e8);
        final int row_i = r, col_i = c;
        b.setOnClickListener(new View.OnClickListener() {
          public void onClick(View v)
          {
            edit_key(row_i, col_i, k);
          }
        });
        line.addView(b, new LinearLayout.LayoutParams(0, dp(52), k.width));
      }
      _keyboard.addView(line, new LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT,
            ViewGroup.LayoutParams.WRAP_CONTENT));
    }
  }

  /** The text shown for a key value in the editor. [null] for keys that
      can't be shown as text (icons, modifiers, ...). */
  static String text_of_value(KeyValue kv)
  {
    if (kv == null)
      return "";
    switch (kv.getKind())
    {
      case Char:
        char c = kv.getChar();
        if (c >= '' && c <= '') // Private use, like T9 keys
          return KeyOverrides.name_of(kv);
        return String.valueOf(c);
      case String:
        return kv.getString();
      default:
        return KeyOverrides.name_of(kv);
    }
  }

  void edit_key(final int row, final int col, KeyboardData.Key k)
  {
    final EditText[] fields = new EditText[9];
    final String[] original = new String[9];
    LinearLayout grid = new LinearLayout(this);
    grid.setOrientation(LinearLayout.VERTICAL);
    grid.setPadding(dp(16), dp(8), dp(16), 0);
    for (int line = 0; line < 3; line++)
    {
      LinearLayout l = new LinearLayout(this);
      l.setOrientation(LinearLayout.HORIZONTAL);
      for (int j = 0; j < 3; j++)
      {
        int i = GRID[line * 3 + j];
        KeyValue kv = k.getKeyValue(i);
        String text = text_of_value(kv);
        EditText e = new EditText(this);
        e.setSingleLine(true);
        e.setInputType(InputType.TYPE_CLASS_TEXT
            | InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS);
        e.setGravity(Gravity.CENTER);
        e.setTextSize(TypedValue.COMPLEX_UNIT_SP, i == 0 ? 22 : 18);
        if (text == null)
        {
          // Keep the key unless something is typed.
          e.setHint(R.string.key_editor_special);
          original[i] = "";
        }
        else
        {
          e.setText(text);
          original[i] = text;
        }
        fields[i] = e;
        l.addView(e, new LinearLayout.LayoutParams(0,
              ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
      }
      grid.addView(l);
    }
    final boolean[] special = new boolean[9];
    for (int i = 0; i < 9; i++)
      special[i] = text_of_value(k.getKeyValue(i)) == null;
    new AlertDialog.Builder(this)
      .setTitle(R.string.key_editor_dialog_title)
      .setMessage(R.string.key_editor_dialog_help)
      .setView(grid)
      .setPositiveButton(android.R.string.ok,
          new DialogInterface.OnClickListener() {
            public void onClick(DialogInterface d, int which)
            {
              for (int i = 0; i < 9; i++)
              {
                String t = fields[i].getText().toString();
                if (t.equals(original[i]))
                  continue;
                if (special[i] && t.trim().isEmpty() && !t.isEmpty())
                  t = ""; // A space removes a special key
                else
                  t = t.trim();
                _overrides.set(_layout_name, row, col, i, t);
              }
              save();
            }
          })
      .setNegativeButton(android.R.string.cancel, null)
      .setNeutralButton(R.string.key_editor_reset_key,
          new DialogInterface.OnClickListener() {
            public void onClick(DialogInterface d, int which)
            {
              _overrides.reset(_layout_name, row, col);
              save();
            }
          })
      .show();
  }

  void save()
  {
    SharedPreferences.Editor e = _prefs.edit();
    _overrides.save(e);
    e.apply();
    DirectBootAwarePreferences.copy_preferences_to_protected_storage(this,
        _prefs);
    refresh_keyboard();
  }
}
