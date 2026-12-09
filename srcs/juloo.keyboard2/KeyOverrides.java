package juloo.keyboard2;

import android.content.SharedPreferences;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;

/** Changes made by the user to the keys of a layout, with the key editor
    ([KeyEditorActivity]). Each override sets one of the 9 values of a key,
    identified by the layout name, the row and the column.

    Stored in the "key_overrides" preference, one override per line:
    [layout \t row \t col \t index \t value]. An empty value removes the
    key value. */
public final class KeyOverrides
{
  public static final String PREF = "key_overrides";

  /** Layout name -> "row:col" -> the 9 values, [null] for no override. */
  final HashMap<String, TreeMap<String, String[]>> _overrides =
    new HashMap<String, TreeMap<String, String[]>>();

  public static KeyOverrides load(SharedPreferences prefs)
  {
    KeyOverrides o = new KeyOverrides();
    String s = prefs.getString(PREF, "");
    for (String line : s.split("\n"))
    {
      String[] f = line.split("\t", -1);
      if (f.length != 5)
        continue;
      try
      {
        int index = Integer.parseInt(f[3]);
        if (index >= 0 && index < 9)
          o.set(f[0], Integer.parseInt(f[1]), Integer.parseInt(f[2]), index,
              f[4]);
      }
      catch (NumberFormatException e) {}
    }
    return o;
  }

  public void save(SharedPreferences.Editor e)
  {
    StringBuilder b = new StringBuilder();
    for (Map.Entry<String, TreeMap<String, String[]>> l : _overrides.entrySet())
      for (Map.Entry<String, String[]> k : l.getValue().entrySet())
      {
        String[] pos = k.getKey().split(":");
        String[] values = k.getValue();
        for (int i = 0; i < 9; i++)
          if (values[i] != null)
            b.append(l.getKey()).append('\t').append(pos[0]).append('\t')
              .append(pos[1]).append('\t').append(i).append('\t')
              .append(values[i]).append('\n');
      }
    e.putString(PREF, b.toString());
  }

  /** The overrides of a key, [null] if it has none. */
  public String[] get(String layout, int row, int col)
  {
    TreeMap<String, String[]> keys = _overrides.get(layout);
    return (keys == null) ? null : keys.get(row + ":" + col);
  }

  /** [value] is [null] to remove the override, empty to remove the key
      value. */
  public void set(String layout, int row, int col, int index, String value)
  {
    TreeMap<String, String[]> keys = _overrides.get(layout);
    if (keys == null)
    {
      keys = new TreeMap<String, String[]>();
      _overrides.put(layout, keys);
    }
    String pos = row + ":" + col;
    String[] values = keys.get(pos);
    if (values == null)
    {
      values = new String[9];
      keys.put(pos, values);
    }
    values[index] = value;
  }

  /** Remove every overrides of a key. */
  public void reset(String layout, int row, int col)
  {
    TreeMap<String, String[]> keys = _overrides.get(layout);
    if (keys != null)
      keys.remove(row + ":" + col);
  }

  /** Remove every overrides of a layout. */
  public void reset(String layout)
  {
    _overrides.remove(layout);
  }

  public boolean has_overrides(String layout)
  {
    TreeMap<String, String[]> keys = _overrides.get(layout);
    return keys != null && !keys.isEmpty();
  }

  /** Name under which the changes to the bottom row, shared by every
      layouts, are stored. */
  public static final String BOTTOM_ROW = "_bottom_row";

  /** The layout with the user's changes. */
  public KeyboardData apply(KeyboardData kw)
  {
    if (kw == null || kw.name == null || !has_overrides(kw.name))
      return kw;
    return kw.with_rows(apply_rows(kw.name, kw.rows));
  }

  /** The bottom row with the user's changes. */
  public KeyboardData.Row apply_bottom_row(KeyboardData.Row row)
  {
    if (row == null || !has_overrides(BOTTOM_ROW))
      return row;
    List<KeyboardData.Row> rows = new ArrayList<KeyboardData.Row>();
    rows.add(row);
    return apply_rows(BOTTOM_ROW, rows).get(0);
  }

  public List<KeyboardData.Row> apply_rows(String name,
      List<KeyboardData.Row> in_rows)
  {
    TreeMap<String, String[]> keys = _overrides.get(name);
    if (keys == null || keys.isEmpty())
      return in_rows;
    List<KeyboardData.Row> rows = new ArrayList<KeyboardData.Row>();
    for (int r = 0; r < in_rows.size(); r++)
    {
      KeyboardData.Row row = in_rows.get(r);
      List<KeyboardData.Key> ks = new ArrayList<KeyboardData.Key>(row.keys);
      for (int c = 0; c < ks.size(); c++)
      {
        String[] values = keys.get(r + ":" + c);
        if (values == null)
          continue;
        KeyboardData.Key k = ks.get(c);
        for (int i = 0; i < 9; i++)
          if (values[i] != null)
            k = k.withKeyValue(i, value_of_string(values[i]));
        ks.set(c, k);
      }
      rows.add(row.with_keys(ks));
    }
    return rows;
  }

  /** [null] for an empty string. Otherwise, the same syntax as in layouts:
      a symbol or a key name like "copy" or "esc". */
  public static KeyValue value_of_string(String s)
  {
    if (s.isEmpty())
      return null;
    String alias = ALIASES.get(s.toLowerCase());
    return KeyValue.getKeyByName(alias != null ? alias : s);
  }

  /** Labels that can be typed in place of a key name. */
  static final java.util.HashMap<String, String> ALIASES =
    new java.util.HashMap<String, String>();
  static
  {
    ALIASES.put("123+", "switch_numeric");
    ALIASES.put("123", "switch_numeric");
    ALIASES.put("abc", "switch_text");
    ALIASES.put("emoji", "switch_emoji");
    ALIASES.put("clipboard", "switch_clipboard");
    ALIASES.put("settings", "config");
  }

  /** Special keys shown by name in the editor. */
  static final String[] KNOWN_NAMES = new String[]{
    "switch_numeric", "switch_text", "switch_emoji", "switch_clipboard",
    "switch_greekmath", "switch_forward", "switch_backward", "change_method",
    "config", "ctrl", "alt", "fn", "meta", "shift", "compose", "superscript",
    "subscript", "enter", "action", "backspace", "delete", "delete_slider",
    "esc", "tab", "space", "left", "right", "up", "down", "home", "end",
    "page_up", "page_down", "cursor_left", "cursor_right", "copy", "paste",
    "cut", "selectAll", "undo", "redo", "voice_typing", "phrases",
  };

  /** The name of a special key, or [null] if it isn't a known one. */
  public static String name_of(KeyValue kv)
  {
    if (kv == null)
      return null;
    for (String n : KNOWN_NAMES)
    {
      try
      {
        if (kv.equals(KeyValue.getKeyByName(n)))
          return n;
      }
      catch (Exception e) {}
    }
    return null;
  }
}
