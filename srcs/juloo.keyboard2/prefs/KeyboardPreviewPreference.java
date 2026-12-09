package juloo.keyboard2.prefs;

import android.content.Context;
import android.content.SharedPreferences;
import android.preference.Preference;
import android.preference.PreferenceManager;
import android.util.AttributeSet;
import android.util.TypedValue;
import android.view.View;
import android.view.ViewGroup;
import android.widget.ImageView;

/** A preview of the keyboard with the current style settings. */
public class KeyboardPreviewPreference extends Preference
  implements SharedPreferences.OnSharedPreferenceChangeListener
{
  public KeyboardPreviewPreference(Context ctx, AttributeSet attrs)
  {
    super(ctx, attrs);
    setSelectable(false);
    setPersistent(false);
  }

  @Override
  protected void onAttachedToHierarchy(PreferenceManager pm)
  {
    super.onAttachedToHierarchy(pm);
    getSharedPreferences().registerOnSharedPreferenceChangeListener(this);
  }

  @Override
  public void onSharedPreferenceChanged(SharedPreferences p, String key)
  {
    notifyChanged();
  }

  @Override
  protected View onCreateView(ViewGroup parent)
  {
    ImageView img = new ImageView(getContext());
    img.setAdjustViewBounds(true);
    int pad = (int)TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, 8,
        getContext().getResources().getDisplayMetrics());
    img.setPadding(pad, pad, pad, pad);
    return img;
  }

  @Override
  protected void onBindView(View view)
  {
    ImageView img = (ImageView)view;
    try
    {
      img.setImageBitmap(KeyboardPreview.render(getContext(),
            getSharedPreferences(), null, null, 0));
    }
    catch (Exception e)
    {
      img.setImageBitmap(null);
    }
  }
}
