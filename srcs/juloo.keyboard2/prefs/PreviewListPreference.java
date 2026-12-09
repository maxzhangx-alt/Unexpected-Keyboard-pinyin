package juloo.keyboard2.prefs;

import android.app.AlertDialog;
import android.content.Context;
import android.content.DialogInterface;
import android.graphics.Bitmap;
import android.preference.ListPreference;
import android.util.AttributeSet;
import android.util.TypedValue;
import android.view.View;
import android.view.ViewGroup;
import android.widget.BaseAdapter;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;

/** A [ListPreference] that shows a preview of the keyboard for every
    choice. Used for the theme and the key style. */
public class PreviewListPreference extends ListPreference
{
  public PreviewListPreference(Context ctx, AttributeSet attrs)
  {
    super(ctx, attrs);
  }

  @Override
  protected void onPrepareDialogBuilder(AlertDialog.Builder builder)
  {
    final CharSequence[] entries = getEntries();
    final CharSequence[] values = getEntryValues();
    final int selected = findIndexOfValue(getValue());
    builder.setSingleChoiceItems(new Adapter(entries, values, selected),
        selected, new DialogInterface.OnClickListener() {
          public void onClick(DialogInterface d, int which)
          {
            String v = values[which].toString();
            if (callChangeListener(v))
              setValue(v);
            d.dismiss();
          }
        });
    builder.setPositiveButton(null, null);
  }

  final class Adapter extends BaseAdapter
  {
    final CharSequence[] _entries;
    final CharSequence[] _values;
    final int _selected;
    final Bitmap[] _previews;

    Adapter(CharSequence[] entries, CharSequence[] values, int selected)
    {
      _entries = entries;
      _values = values;
      _selected = selected;
      _previews = new Bitmap[entries.length];
    }

    public int getCount() { return _entries.length; }
    public Object getItem(int i) { return _entries[i]; }
    public long getItemId(int i) { return i; }

    public View getView(int i, View convert, ViewGroup parent)
    {
      Context ctx = parent.getContext();
      int pad = (int)TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, 12,
          ctx.getResources().getDisplayMetrics());
      LinearLayout l = new LinearLayout(ctx);
      l.setOrientation(LinearLayout.VERTICAL);
      l.setPadding(pad * 2, pad, pad * 2, pad);
      TextView t = new TextView(ctx);
      t.setText((i == _selected ? "✓ " : "") + _entries[i]);
      t.setTextSize(TypedValue.COMPLEX_UNIT_SP, 16);
      l.addView(t);
      if (_previews[i] == null)
      {
        int w = parent.getWidth() - pad * 4;
        try
        {
          _previews[i] = KeyboardPreview.render(ctx, getSharedPreferences(),
              getKey(), _values[i].toString(), w > 0 ? w : 600);
        }
        catch (Exception e) {}
      }
      if (_previews[i] != null)
      {
        ImageView img = new ImageView(ctx);
        img.setImageBitmap(_previews[i]);
        img.setAdjustViewBounds(true);
        LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT,
            ViewGroup.LayoutParams.WRAP_CONTENT);
        p.topMargin = pad / 2;
        l.addView(img, p);
      }
      return l;
    }
  }
}
