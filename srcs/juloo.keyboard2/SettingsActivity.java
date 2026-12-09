package juloo.keyboard2;

import android.app.AlertDialog;
import android.content.DialogInterface;
import android.content.SharedPreferences;
import android.preference.EditTextPreference;
import android.text.InputType;
import android.view.Gravity;
import android.widget.EditText;
import android.content.res.Configuration;
import android.os.Build;
import android.os.Bundle;
import android.preference.PreferenceActivity;
import android.preference.PreferenceManager;

public class SettingsActivity extends PreferenceActivity
{
  /** Open the editor of the common phrases directly. */
  public static final String EXTRA_EDIT_PHRASES = "edit_pinyin_phrases";

  @Override
  public void onCreate(Bundle savedInstanceState)
  {
    super.onCreate(savedInstanceState);
    // The preferences can't be read when in direct-boot mode. Avoid crashing
    // and don't allow changing the settings.
    // Run the config migration on this prefs as it might be different from the
    // one used by the keyboard, which have been migrated.
    try
    {
      Config.migrate(getPreferenceManager().getSharedPreferences());
    }
    catch (Exception _e) { fallbackEncrypted(); return; }
    addPreferencesFromResource(R.xml.settings);

    boolean foldableDevice = FoldStateTracker.isFoldableDevice(this);
    findPreference("margin_bottom_portrait_unfolded").setEnabled(foldableDevice);
    findPreference("margin_bottom_landscape_unfolded").setEnabled(foldableDevice);
    findPreference("horizontal_margin_portrait_unfolded").setEnabled(foldableDevice);
    findPreference("horizontal_margin_landscape_unfolded").setEnabled(foldableDevice);
    findPreference("keyboard_height_unfolded").setEnabled(foldableDevice);
    findPreference("keyboard_height_landscape_unfolded").setEnabled(foldableDevice);
    findPreference("key_editor").setOnPreferenceClickListener(
        new android.preference.Preference.OnPreferenceClickListener() {
          public boolean onPreferenceClick(android.preference.Preference p)
          {
            startActivity(new android.content.Intent(SettingsActivity.this,
                  KeyEditorActivity.class));
            return true;
          }
        });
    if (getIntent().getBooleanExtra(EXTRA_EDIT_PHRASES, false))
      edit_phrases();
  }

  /** A dialog to edit the common phrases, one per line. The activity is
      closed afterwards, going back to the app being typed in. */
  void edit_phrases()
  {
    final EditTextPreference pref =
      (EditTextPreference)findPreference("pinyin_phrases");
    final EditText text = new EditText(this);
    text.setInputType(InputType.TYPE_CLASS_TEXT
        | InputType.TYPE_TEXT_FLAG_MULTI_LINE);
    text.setMinLines(5);
    text.setGravity(Gravity.TOP | Gravity.START);
    text.setText(pref.getText());
    new AlertDialog.Builder(this)
      .setTitle(R.string.pref_pinyin_phrases_title)
      .setMessage(R.string.pref_pinyin_phrases_summary)
      .setView(text)
      .setPositiveButton(android.R.string.ok,
          new DialogInterface.OnClickListener() {
            public void onClick(DialogInterface d, int which)
            {
              pref.setText(text.getText().toString());
            }
          })
      .setNegativeButton(android.R.string.cancel, null)
      .setOnDismissListener(new DialogInterface.OnDismissListener() {
        public void onDismiss(DialogInterface d)
        {
          finish();
        }
      })
      .show();
  }

  void fallbackEncrypted()
  {
    // Can't communicate with the user here.
    finish();
  }

  protected void onStop()
  {
    DirectBootAwarePreferences
      .copy_preferences_to_protected_storage(this,
          getPreferenceManager().getSharedPreferences());
    super.onStop();
  }
}
