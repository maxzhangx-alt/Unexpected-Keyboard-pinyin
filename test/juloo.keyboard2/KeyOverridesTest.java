package juloo.keyboard2;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import org.junit.Test;
import static org.junit.Assert.*;

public class KeyOverridesTest
{
  static KeyboardData.Key key(String c, String ne)
  {
    KeyValue[] ks = new KeyValue[9];
    ks[0] = KeyValue.getKeyByName(c);
    if (ne != null)
      ks[2] = KeyValue.getKeyByName(ne);
    return new KeyboardData.Key(ks, null, 0, 1f, 0f, null,
        KeyboardData.Key.Role.Normal);
  }

  static KeyboardData layout(String name)
  {
    List<KeyboardData.Row> rows = new ArrayList<KeyboardData.Row>();
    rows.add(new KeyboardData.Row(new ArrayList<KeyboardData.Key>(
            Arrays.asList(key("q", "1"), key("w", "2"))), 1f, 0f));
    rows.add(new KeyboardData.Row(new ArrayList<KeyboardData.Key>(
            Arrays.asList(key("a", null), key("s", "!"))), 1f, 0f));
    return new KeyboardData(rows, 2f, null, null, null, name, true, false,
        true, null);
  }

  @Test
  public void apply()
  {
    KeyOverrides o = new KeyOverrides();
    o.set("L", 1, 1, 2, "？"); // Replace
    o.set("L", 0, 0, 2, ""); // Remove
    o.set("L", 0, 1, 3, "copy"); // Key name
    KeyboardData kw = o.apply(layout("L"));
    assertEquals("？", kw.rows.get(1).keys.get(1).getKeyValue(2).getString());
    assertNull(kw.rows.get(0).keys.get(0).getKeyValue(2));
    assertEquals(KeyValue.getKeyByName("copy"),
        kw.rows.get(0).keys.get(1).getKeyValue(3));
    // Unchanged keys and other layouts
    assertEquals("2", kw.rows.get(0).keys.get(1).getKeyValue(2).getString());
    assertEquals("!", o.apply(layout("Other")).rows.get(1).keys.get(1)
        .getKeyValue(2).getString());
    o.reset("L", 1, 1);
    assertEquals("!", o.apply(layout("L")).rows.get(1).keys.get(1)
        .getKeyValue(2).getString());
  }

  @Test
  public void aliases_and_names()
  {
    KeyValue num = KeyValue.getKeyByName("switch_numeric");
    assertEquals(num, KeyOverrides.value_of_string("123+"));
    assertEquals(num, KeyOverrides.value_of_string("switch_numeric"));
    assertEquals("switch_numeric", KeyOverrides.name_of(num));
    assertEquals("ctrl", KeyOverrides.name_of(KeyValue.getKeyByName("ctrl")));
    assertNull(KeyOverrides.name_of(KeyValue.getKeyByName("a")));
  }

  @Test
  public void bottom_row()
  {
    KeyOverrides o = new KeyOverrides();
    KeyboardData.Row row = layout("L").rows.get(0);
    assertSame(row, o.apply_bottom_row(row));
    o.set(KeyOverrides.BOTTOM_ROW, 0, 0, 0, "123+");
    assertEquals(KeyValue.getKeyByName("switch_numeric"),
        o.apply_bottom_row(row).keys.get(0).getKeyValue(0));
    // Doesn't affect layouts
    assertEquals(row.keys.get(0).getKeyValue(0),
        o.apply(layout("L")).rows.get(0).keys.get(0).getKeyValue(0));
  }
}
