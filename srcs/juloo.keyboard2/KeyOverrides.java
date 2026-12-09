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

  /** The layout with the user's changes. */
  public KeyboardData apply(KeyboardData kw)
  {
    if (kw == null || kw.name == null)
      return kw;
    TreeMap<String, String[]> keys = _overrides.get(kw.name);
    if (keys == null || keys.isEmpty())
      return kw;
    List<KeyboardData.Row> rows = new ArrayList<KeyboardData.Row>();
    for (int r = 0; r < kw.rows.size(); r++)
    {
      KeyboardData.Row row = kw.rows.get(r);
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
    return kw.with_rows(rows);
  }

  /** [null] for an empty string. Otherwise, the same syntax as in layouts:
      a symbol or a key name like "copy" or "esc". */
  public static KeyValue value_of_string(String s)
  {
    if (s.isEmpty())
      return null;
    return KeyValue.getKeyByName(s);
  }
}
