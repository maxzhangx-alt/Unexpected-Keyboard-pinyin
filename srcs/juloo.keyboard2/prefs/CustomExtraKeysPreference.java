package juloo.keyboard2.prefs;

import android.app.AlertDialog;
import android.content.Context;
import android.content.DialogInterface;
import android.content.SharedPreferences;
import android.preference.Preference;
import android.preference.PreferenceCategory;
import android.util.AttributeSet;
import android.view.View;
import android.view.ViewGroup;
import android.widget.ArrayAdapter;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.Spinner;
import android.widget.TextView;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import juloo.keyboard2.*;
import org.json.JSONArray;
import org.json.JSONException;

/** Allows to enter custom keys to be added to the keyboard. This shows up at
    the top of the "Add keys to the keyboard" option. */
public class CustomExtraKeysPreference extends ListGroupPreference<String>
{
  /** This pref stores a list of strings encoded as JSON. */
  static final String KEY = "custom_extra_keys";
  static final ListGroupPreference.Serializer<String> SERIALIZER =
    new ListGroupPreference.StringSerializer();

  public CustomExtraKeysPreference(Context context, AttributeSet attrs)
  {
    super(context, attrs);
    setKey(KEY);
  }

  public static Map<KeyValue, KeyboardData.PreferredPos> get(SharedPreferences prefs)
  {
    Map<KeyValue, KeyboardData.PreferredPos> kvs =
      new HashMap<KeyValue, KeyboardData.PreferredPos>();
    List<String> key_names = load_from_preferences(KEY, prefs, null, SERIALIZER);
    if (key_names != null)
    {
      for (String entry : key_names)
      {
        Entry e = Entry.parse(entry);
        KeyboardData.PreferredPos pos = KeyboardData.PreferredPos.DEFAULT;
        if (e.target != null && e.dir >= 1)
          pos = KeyboardData.PreferredPos.forced(
              KeyValue.getKeyByName(e.target), e.dir);
        kvs.put(KeyValue.getKeyByName(e.symbol), pos);
      }
    }
    return kvs;
  }

  /** A custom key, optionally placed at a chosen corner of a chosen key.
      Stored as "symbol", or "symbol TAB key TAB direction". */
  static final class Entry
  {
    String symbol;
    /** Name of the key on which to place the symbol. Might be null. */
    String target = null;
    /** Direction on [target], as in [KeyboardData.Key.keys]. */
    int dir = -1;

    static Entry parse(String s)
    {
      Entry e = new Entry();
      String[] p = s.split("\t", -1);
      e.symbol = p[0];
      if (p.length == 3 && !p[1].isEmpty())
      {
        e.target = p[1];
        try { e.dir = Integer.parseInt(p[2]); }
        catch (NumberFormatException _e) { e.target = null; }
      }
      return e;
    }

    String serialize()
    {
      if (target == null || dir < 1)
        return symbol;
      return symbol + "\t" + target + "\t" + dir;
    }
  }

  /** Directions offered in the dialog, in the order of [DIR_LABELS]. The
      first is "automatic". */
  static final int[] DIRS = { -1, 1, 7, 2, 5, 6, 3, 8, 4 };
  static final String[] DIR_LABELS =
    { null, "↖", "↑", "↗", "←", "→", "↙", "↓", "↘" };

  static String dir_label(int dir)
  {
    for (int i = 1; i < DIRS.length; i++)
      if (DIRS[i] == dir)
        return DIR_LABELS[i];
    return "";
  }

  String label_of_value(String value, int i)
  {
    Entry e = Entry.parse(value);
    if (e.target == null)
      return e.symbol;
    return e.symbol + "   →  " + e.target + " " + dir_label(e.dir);
  }

  @Override
  void select(final SelectionCallback<String> callback, String old_value)
  {
    Context ctx = getContext();
    Entry old = Entry.parse(old_value == null ? "" : old_value);
    int pad = (int)(16 * ctx.getResources().getDisplayMetrics().density);
    LinearLayout content = new LinearLayout(ctx);
    content.setOrientation(LinearLayout.VERTICAL);
    content.setPadding(pad, pad / 2, pad, 0);
    final EditText symbol = new EditText(ctx);
    symbol.setHint(R.string.pref_dialog_edit_text);
    symbol.setSingleLine(true);
    symbol.setText(old.symbol);
    content.addView(symbol);
    TextView pos_label = new TextView(ctx);
    pos_label.setText(R.string.pref_extra_keys_custom_position);
    pos_label.setPadding(0, pad, 0, 0);
    content.addView(pos_label);
    LinearLayout pos_row = new LinearLayout(ctx);
    pos_row.setOrientation(LinearLayout.HORIZONTAL);
    final EditText target = new EditText(ctx);
    target.setHint(R.string.pref_extra_keys_custom_target);
    target.setSingleLine(true);
    if (old.target != null)
      target.setText(old.target);
    pos_row.addView(target, new LinearLayout.LayoutParams(0,
          LinearLayout.LayoutParams.WRAP_CONTENT, 1f));
    final Spinner dir = new Spinner(ctx);
    String[] labels = DIR_LABELS.clone();
    labels[0] = ctx.getString(R.string.pref_extra_keys_custom_auto);
    dir.setAdapter(new ArrayAdapter<String>(ctx,
          android.R.layout.simple_spinner_dropdown_item, labels));
    for (int i = 0; i < DIRS.length; i++)
      if (DIRS[i] == old.dir && old.target != null)
        dir.setSelection(i);
    pos_row.addView(dir);
    content.addView(pos_row);
    new AlertDialog.Builder(ctx)
      .setView(content)
      .setPositiveButton(android.R.string.ok, new DialogInterface.OnClickListener(){
        public void onClick(DialogInterface dialog, int which)
        {
          Entry e = new Entry();
          e.symbol = symbol.getText().toString();
          if (e.symbol.equals(""))
            return;
          String t = target.getText().toString().trim();
          int d = DIRS[dir.getSelectedItemPosition()];
          if (!t.isEmpty() && d >= 1)
          {
            e.target = t;
            e.dir = d;
          }
          callback.select(e.serialize());
        }
      })
      .setNegativeButton(android.R.string.cancel, null)
      .show();
  }

  @Override
  Serializer<String> get_serializer() { return SERIALIZER; }
}
