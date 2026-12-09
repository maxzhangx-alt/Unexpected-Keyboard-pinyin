package juloo.keyboard2;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import org.junit.Test;
import static org.junit.Assert.*;

public class BottomRowTest
{
  static KeyboardData.Row row(float h)
  {
    KeyboardData.Key k = new KeyboardData.Key(new KeyValue[9], null, 0, 1f,
        0f, null, KeyboardData.Key.Role.Normal);
    return new KeyboardData.Row(new ArrayList<KeyboardData.Key>(
          Arrays.asList(k)), h, 0f);
  }

  @Test
  public void smaller_bottom_row_keeps_the_height()
  {
    List<KeyboardData.Row> rows = new ArrayList<KeyboardData.Row>();
    for (int i = 0; i < 3; i++)
      rows.add(row(1f));
    KeyboardData kw = new KeyboardData(rows, 1f, null, null, null, "L",
        true, false, true, null);
    KeyboardData full = LayoutModifier.add_bottom_row(kw, row(0.95f), 1f);
    KeyboardData small = LayoutModifier.add_bottom_row(kw, row(0.95f), 0.75f);
    assertEquals(full.keysHeight, small.keysHeight, 1e-4f);
    assertEquals(0.7125f, small.rows.get(3).height, 1e-4f);
    assertTrue(small.rows.get(0).height > 1.07f);
  }
}
