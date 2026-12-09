package juloo.keyboard2;

import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.res.Configuration;
import android.graphics.drawable.Drawable;
import android.inputmethodservice.InputMethodService;
import android.os.Build.VERSION;
import android.os.Handler;
import android.os.IBinder;
import android.text.InputType;
import android.util.Log;
import android.util.LogPrinter;
import android.view.*;
import android.view.inputmethod.EditorInfo;
import android.view.inputmethod.InputConnection;
import android.view.inputmethod.InputMethodManager;
import android.view.inputmethod.InputMethodSubtype;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import java.util.AbstractMap.SimpleEntry;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import juloo.cdict.Cdict;
import juloo.keyboard2.dict.Dictionaries;
import juloo.keyboard2.dict.DictionariesActivity;
import juloo.keyboard2.dict.DictionarySwitcher;
import juloo.keyboard2.pinyin.PinyinCandidatesGrid;
import juloo.keyboard2.pinyin.PinyinCandidatesView;
import juloo.keyboard2.pinyin.PinyinComposer;
import juloo.keyboard2.pinyin.PinyinEngine;
import juloo.keyboard2.prefs.LayoutsPreference;
import juloo.keyboard2.suggestions.CandidatesView;
import juloo.keyboard2.suggestions.Suggestions;

public class Keyboard2 extends InputMethodService
  implements SharedPreferences.OnSharedPreferenceChangeListener
{
  /** The view containing the keyboard and candidates view. */
  private ViewGroup _keyboard_container_view;
  private Keyboard2View _keyboard_layout_view;
  private CandidatesView _candidates_view;
  private PinyinCandidatesView _pinyin_candidates_view;
  /** Shown in place of the keyboard when the candidates are expanded. */
  private PinyinCandidatesGrid _pinyin_candidates_grid;
  private boolean _pinyin_grid_shown = false;
  /** Whether the grid shows the common phrases instead of candidates. The
      first item is a button to close the grid. */
  private boolean _grid_phrases = false;
  static final String GRID_CLOSE = "⌨";
  private List<PinyinEngine.Candidate> _pinyin_candidates = new ArrayList<PinyinEngine.Candidate>();
  private List<String> _pinyin_spellings = new ArrayList<String>();
  /** Last non-pinyin layout used, for [SWITCH_PINYIN]. */
  private int _last_non_pinyin_layout = -1;
  /** Whether the current editor accepts pinyin input. */
  private boolean _pinyin_allowed = false;
  private Suggestions _suggestions;
  private KeyEventHandler _keyeventhandler;
  /** If not 'null', the layout to use instead of [_config.current_layout]. */
  private KeyboardData _currentSpecialLayout;
  /** Layout associated with the currently selected locale. Not 'null'. */
  private KeyboardData _localeTextLayout;
  /** Installed and current locales. */
  private Dictionaries _dictionaries;
  private ViewGroup _emojiPane = null;
  private ViewGroup _clipboard_pane = null;
  private Handler _handler;

  private Config _config;

  private FoldStateTracker _foldStateTracker;

  /** Layout currently visible before it has been modified. */
  KeyboardData current_layout_unmodified()
  {
    if (_currentSpecialLayout != null)
      return _currentSpecialLayout;
    KeyboardData layout = null;
    int layout_i = _config.get_current_layout();
    if (layout_i >= _config.layouts.size())
      layout_i = 0;
    if (layout_i < _config.layouts.size())
      layout = _config.layouts.get(layout_i);
    if (layout == null)
      layout = _localeTextLayout;
    return layout;
  }

  /** Layout currently visible. */
  KeyboardData current_layout()
  {
    if (_currentSpecialLayout != null)
      return _currentSpecialLayout;
    return LayoutModifier.modify_layout(current_layout_unmodified());
  }

  void setTextLayout(int l)
  {
    _config.set_current_layout(l);
    _currentSpecialLayout = null;
    // The active dictionary depends on the current layout.
    refresh_current_dictionary();
    refresh_candidates_view();
    _keyboard_layout_view.setKeyboard(current_layout());
  }

  void incrTextLayout(int delta)
  {
    int s = _config.layouts.size();
    setTextLayout((_config.get_current_layout() + delta + s) % s);
  }

  void setSpecialLayout(KeyboardData l)
  {
    _currentSpecialLayout = l;
    _keyboard_layout_view.setKeyboard(l);
    refresh_candidates_view();
  }

  /** Whether the visible layout uses pinyin input. */
  boolean is_pinyin_mode()
  {
    if (!_pinyin_allowed || _currentSpecialLayout != null)
      return false;
    KeyboardData l = current_layout_unmodified();
    return l != null && "pinyin".equals(l.ime);
  }

  KeyboardData loadLayout(int layout_id)
  {
    return KeyboardData.load(getResources(), layout_id);
  }

  /** Load a layout that contains a numpad. */
  KeyboardData loadNumpad(int layout_id)
  {
    return LayoutModifier.modify_numpad(KeyboardData.load(getResources(), layout_id),
        current_layout_unmodified());
  }

  KeyboardData loadNumericLayout()
  {
    return loadNumpad(_config.orientation_landscape ?
        R.xml.numeric_landscape : R.xml.numeric);
  }

  KeyboardData loadPinentry(int layout_id)
  {
    return LayoutModifier.modify_pinentry(KeyboardData.load(getResources(), layout_id),
        current_layout_unmodified());
  }

  @Override
  public void onCreate()
  {
    super.onCreate();
    SharedPreferences prefs = DirectBootAwarePreferences.get_shared_preferences(this);
    _handler = new Handler(getMainLooper());
    _foldStateTracker = new FoldStateTracker(this);
    _dictionaries = Dictionaries.instance(this);
    Config.initGlobalConfig(prefs, getResources(),
        _foldStateTracker.isUnfolded(), _dictionaries);
    _config = Config.globalConfig();
    Receiver recvr = this.new Receiver();
    _suggestions = new Suggestions(recvr, _config);
    _keyeventhandler = new KeyEventHandler(_config, recvr, _suggestions);
    KeyValue.Stateful._handler = recvr;
    _config.handler = _keyeventhandler;
    prefs.registerOnSharedPreferenceChangeListener(this);
    Logs.set_debug_logs(getResources().getBoolean(R.bool.debug_logs));
    refreshSubtypeImm();
    create_keyboard_view();
    ClipboardHistoryService.on_startup(this, _keyeventhandler);
    _foldStateTracker.setChangedCallback(() -> { refresh_config(); });
  }

  @Override
  public void onDestroy() {
    super.onDestroy();

    _foldStateTracker.close();
  }

  private void create_keyboard_view()
  {
    _keyboard_container_view = (ViewGroup)inflate_view(R.layout.keyboard);
    _keyboard_layout_view = (Keyboard2View)_keyboard_container_view.findViewById(R.id.keyboard_view);
    _candidates_view = (CandidatesView)_keyboard_container_view.findViewById(R.id.candidates_view);
    _pinyin_candidates_view = (PinyinCandidatesView)_keyboard_container_view.findViewById(R.id.pinyin_candidates_view);
    _pinyin_candidates_grid = (PinyinCandidatesGrid)_keyboard_container_view.findViewById(R.id.pinyin_candidates_grid);
    PinyinCandidatesView.Listener l = new PinyinCandidatesView.Listener() {
      public void pinyin_candidate_selected(int index)
      {
        boolean phrases = _pinyin_grid_shown && _grid_phrases;
        if (phrases && index == PHRASE_ADD)
        {
          add_phrase_from_clipboard();
          return;
        }
        show_pinyin_grid(false);
        if (!phrases)
          _keyeventhandler.pinyin_candidate_selected(index);
        else if (index == PHRASE_EDIT)
        {
          Intent intent = new Intent(Keyboard2.this, SettingsActivity.class);
          intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
          intent.putExtra(SettingsActivity.EXTRA_EDIT_PHRASES, true);
          startActivity(intent);
        }
        else
        {
          int i = index - PHRASES_FIRST;
          if (i >= 0 && i < _config.pinyin_phrases.size())
            _keyeventhandler.insert_phrase(_config.pinyin_phrases.get(i));
        }
      }

      public void pinyin_show_phrases()
      {
        show_phrases();
      }

      public void pinyin_candidate_long_pressed(int index)
      {
        if (_pinyin_grid_shown && _grid_phrases)
        {
          remove_phrase(index - PHRASES_FIRST);
          return;
        }
        boolean[] was_learned = new boolean[1];
        PinyinEngine.Candidate c =
          _keyeventhandler.pinyin_forget(index, was_learned);
        if (c == null)
          return;
        android.widget.Toast.makeText(Keyboard2.this,
            getString(was_learned[0] ? R.string.pinyin_forgotten
              : R.string.pinyin_demoted, c.text),
            android.widget.Toast.LENGTH_SHORT).show();
      }

      public void pinyin_toggle_grid()
      {
        show_pinyin_grid(!_pinyin_grid_shown);
      }

      public void pinyin_spelling_selected(int index)
      {
        _keyeventhandler.pinyin_spelling_selected(index);
      }
    };
    _pinyin_candidates_view.set_listener(l);
    _pinyin_candidates_grid.set_listener(l);
    _pinyin_grid_shown = false;
  }

  /** Show the common phrases in place of the keyboard, or hide them. */
  void show_phrases()
  {
    if (_pinyin_grid_shown)
    {
      show_pinyin_grid(false);
      return;
    }
    _grid_phrases = true;
    open_grid();
    refresh_phrases_grid();
  }

  /** Items of the phrases grid: buttons, then the phrases. */
  static final int PHRASE_ADD = 1;
  static final int PHRASE_EDIT = 2;
  static final int PHRASES_FIRST = 3;

  void refresh_phrases_grid()
  {
    ArrayList<String> items = new ArrayList<String>();
    items.add(GRID_CLOSE);
    items.add(getString(R.string.pinyin_phrase_add_button));
    items.add(getString(R.string.pinyin_phrase_edit_button));
    items.addAll(_config.pinyin_phrases);
    _pinyin_candidates_grid.set_items(items, grid_row_height(),
        grid_text_size());
  }

  /** Add the text in the clipboard to the common phrases. */
  void add_phrase_from_clipboard()
  {
    String text = null;
    try
    {
      android.content.ClipboardManager cm = (android.content.ClipboardManager)
        getSystemService(CLIPBOARD_SERVICE);
      android.content.ClipData clip = cm.getPrimaryClip();
      if (clip != null && clip.getItemCount() > 0)
      {
        CharSequence t = clip.getItemAt(0).coerceToText(this);
        if (t != null)
          text = t.toString().replace('\n', ' ').trim();
      }
    }
    catch (Exception e) {}
    if (text == null || text.isEmpty())
    {
      toast(getString(R.string.pinyin_phrase_clipboard_empty));
      return;
    }
    ArrayList<String> phrases = new ArrayList<String>(_config.pinyin_phrases);
    if (!phrases.contains(text))
      phrases.add(text);
    save_phrases(phrases);
    toast(getString(R.string.pinyin_phrase_added, text));
  }

  void remove_phrase(int i)
  {
    if (i < 0 || i >= _config.pinyin_phrases.size())
      return;
    ArrayList<String> phrases = new ArrayList<String>(_config.pinyin_phrases);
    String removed = phrases.remove(i);
    save_phrases(phrases);
    toast(getString(R.string.pinyin_phrase_removed, removed));
  }

  /** Store the phrases where both the keyboard and the settings read them. */
  void save_phrases(List<String> phrases)
  {
    _config.pinyin_phrases = phrases;
    String v = android.text.TextUtils.join("\n", phrases);
    DirectBootAwarePreferences.get_shared_preferences(this).edit()
      .putString("pinyin_phrases", v).apply();
    try
    {
      android.preference.PreferenceManager.getDefaultSharedPreferences(this)
        .edit().putString("pinyin_phrases", v).apply();
    }
    catch (Exception e) {} // Device locked
    if (_pinyin_grid_shown && _grid_phrases)
      refresh_phrases_grid();
  }

  void toast(String msg)
  {
    android.widget.Toast.makeText(this, msg,
        android.widget.Toast.LENGTH_SHORT).show();
  }

  int grid_row_height()
  {
    int h = _pinyin_candidates_view.bar_height();
    if (h <= 0)
      h = (int)(_config.keyboard_rows_height_pixels * 0.6f);
    return (int)(h * 1.3f);
  }

  float grid_text_size()
  {
    float s = _pinyin_candidates_view.text_size();
    return (s > 0f) ? s : grid_row_height() * 0.45f;
  }

  void open_grid()
  {
    ViewGroup.LayoutParams p = _pinyin_candidates_grid.getLayoutParams();
    p.height = Math.max(_keyboard_layout_view.getHeight(), grid_row_height() * 4);
    _pinyin_candidates_grid.setLayoutParams(p);
    _keyboard_layout_view.setVisibility(View.GONE);
    _pinyin_candidates_grid.setVisibility(View.VISIBLE);
    _pinyin_grid_shown = true;
    _pinyin_candidates_view.set_grid_shown(!_grid_phrases);
  }

  /** Show every pinyin candidates in place of the keyboard. */
  void show_pinyin_grid(boolean show)
  {
    if (show == _pinyin_grid_shown)
      return;
    if (show)
    {
      if (_pinyin_candidates.isEmpty())
        return;
      _grid_phrases = false;
      open_grid();
      _pinyin_candidates_grid.set_candidates(_pinyin_candidates,
          _pinyin_spellings, grid_row_height(), grid_text_size());
      return;
    }
    else
    {
      _pinyin_candidates_grid.setVisibility(View.GONE);
      _keyboard_layout_view.setVisibility(View.VISIBLE);
    }
    _pinyin_grid_shown = show;
    _pinyin_candidates_view.set_grid_shown(show);
  }

  boolean is_pinyin_layout(int i)
  {
    if (i < 0 || i >= _config.layouts.size())
      return false;
    KeyboardData l = _config.layouts.get(i);
    return l != null && "pinyin".equals(l.ime);
  }

  /** Switch between the pinyin layout and the last other layout. */
  void toggle_pinyin_layout()
  {
    int cur = _config.get_current_layout();
    int n = _config.layouts.size();
    boolean to_pinyin = !is_pinyin_layout(cur);
    int target = -1;
    if (!to_pinyin && _last_non_pinyin_layout >= 0
        && _last_non_pinyin_layout < n
        && !is_pinyin_layout(_last_non_pinyin_layout))
      target = _last_non_pinyin_layout;
    else
      for (int i = 1; i <= n && target < 0; i++)
      {
        int j = (cur + i) % n;
        if (is_pinyin_layout(j) == to_pinyin)
          target = j;
      }
    if (to_pinyin)
      _last_non_pinyin_layout = cur;
    if (target < 0)
      incrTextLayout(1);
    else
      setTextLayout(target);
  }

  InputMethodManager get_imm()
  {
    return (InputMethodManager)getSystemService(INPUT_METHOD_SERVICE);
  }

  private void refreshSubtypeImm()
  {
    _config.shouldOfferVoiceTyping = true;
    KeyboardData default_layout = null;
    _config.device_locales = DeviceLocales.load(this);
    if (_config.device_locales.default_ != null)
    {
      String layout_name = _config.device_locales.default_.default_layout;
      if (layout_name != null)
        default_layout = LayoutsPreference.layout_of_string(getResources(), layout_name);
    }
    _config.extra_keys_subtype = _config.device_locales.extra_keys();
    if (default_layout == null)
      default_layout = loadLayout(R.xml.latn_qwerty_us);
    _localeTextLayout = default_layout;
  }

  private void refresh_current_dictionary()
  {
    _config.should_show_dictionary_switch =
      (_config.device_locales.installed.size() > 0);
    String dict_name = _dictionaries.get_selected(_config);
    if (dict_name == null)
      dict_name = (_config.device_locales.default_ != null) ?
        _config.device_locales.default_.dictionary : null;
    _dictionaries.set_current_dictionary(_config, dict_name);
  }

  /** Remember and apply the dictionary chosen by the user for the current
      context. */
  private void select_dictionary(String dict_name)
  {
    _dictionaries.set_selected(_config, dict_name);
    refresh_current_dictionary();
    refresh_candidates_view();
  }

  private void refresh_candidates_view()
  {
    boolean pinyin = is_pinyin_mode();
    _keyeventhandler.set_pinyin_mode(pinyin);
    if (pinyin)
    {
      _candidates_view.setVisibility(View.GONE);
      _pinyin_candidates_view.refresh_config(_config);
      _pinyin_candidates_view.setVisibility(View.VISIBLE);
      return;
    }
    _pinyin_candidates_view.setVisibility(View.GONE);
    show_pinyin_grid(false);
    boolean should_show =
      _config.suggestions_enabled
      && _config.editor_config.should_show_candidates_view
      && !_config.split_layout;
    if (should_show)
    {
      _candidates_view.refresh_config(_config);
      _keyeventhandler.dictionary_changed();
    }
    _candidates_view.setVisibility(should_show ? View.VISIBLE : View.GONE);
  }

  /** Might re-create the keyboard view. [_keyboard_layout_view.setKeyboard()] and
      [setInputView()] must be called soon after. */
  private void refresh_config()
  {
    int prev_theme = _config.theme;
    _config.refresh(getResources(), _foldStateTracker.isUnfolded(), _dictionaries);
    refresh_current_dictionary();
    // Refreshing the theme config requires re-creating the views
    if (prev_theme != _config.theme)
    {
      create_keyboard_view();
      _emojiPane = null;
      _clipboard_pane = null;
      setInputView(_keyboard_container_view);
    }
    // Set keyboard background opacity
    Drawable bg = _keyboard_container_view.getBackground().mutate();
    bg.setAlpha(_config.keyboardOpacity);
    _keyboard_container_view.setBackground(bg);
    _keyboard_layout_view.reset();
    refresh_candidates_view();
  }

  private KeyboardData refresh_special_layout()
  {
    if (_config.editor_config.numeric_layout)
    {
      switch (_config.selected_number_layout)
      {
        case PIN:
          return loadPinentry(_config.orientation_landscape ?
              R.xml.pin_landscape : R.xml.pin);
        case NUMBER:
          return loadNumericLayout();
      }
    }
    return null;
  }

  @Override
  public void onStartInputView(EditorInfo info, boolean restarting)
  {
    _config.editor_config.refresh(info, getResources());
    _pinyin_allowed = PinyinComposer.editor_supports(info);
    refresh_config();
    _currentSpecialLayout = refresh_special_layout();
    _keyboard_layout_view.setKeyboard(current_layout());
    _keyeventhandler.started();
    setInputView(_keyboard_container_view);
    Logs.debug_startup_input_view(info, _config);
  }

  @Override
  public void setExtractViewShown(boolean shown){
      super.setExtractViewShown(false);
  }

  @Override
  public void setInputView(View v)
  {
    ViewParent parent = v.getParent();
    if (parent != null && parent instanceof ViewGroup)
      ((ViewGroup)parent).removeView(v);
    super.setInputView(v);
    updateSoftInputWindowLayoutParams();
    v.requestApplyInsets();
  }

  @Override
  public void updateFullscreenMode() {
    super.updateFullscreenMode();
    updateSoftInputWindowLayoutParams();
  }

  private void updateSoftInputWindowLayoutParams() {
    final Window window = getWindow().getWindow();
    // On API >= 35, Keyboard2View behaves as edge-to-edge
    // APIs 30 to 34 have visual artifact when edge-to-edge is enabled
    if (VERSION.SDK_INT >= 35)
    {
      WindowManager.LayoutParams wattrs = window.getAttributes();
      wattrs.layoutInDisplayCutoutMode =
        WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_ALWAYS;
      // Allow to draw behind system bars
      wattrs.setFitInsetsTypes(0);
      window.setDecorFitsSystemWindows(false);
    }
    updateLayoutHeightOf(window, ViewGroup.LayoutParams.MATCH_PARENT);
    final View inputArea = window.findViewById(android.R.id.inputArea);

    updateLayoutHeightOf(
            (View) inputArea.getParent(),
            isFullscreenMode()
                    ? ViewGroup.LayoutParams.MATCH_PARENT
                    : ViewGroup.LayoutParams.WRAP_CONTENT);
    updateLayoutGravityOf((View) inputArea.getParent(), Gravity.BOTTOM);

  }

  private static void updateLayoutHeightOf(final Window window, final int layoutHeight) {
    final WindowManager.LayoutParams params = window.getAttributes();
    if (params != null && params.height != layoutHeight) {
      params.height = layoutHeight;
      window.setAttributes(params);
    }
  }

  private static void updateLayoutHeightOf(final View view, final int layoutHeight) {
    final ViewGroup.LayoutParams params = view.getLayoutParams();
    if (params != null && params.height != layoutHeight) {
      params.height = layoutHeight;
      view.setLayoutParams(params);
    }
  }

  private static void updateLayoutGravityOf(final View view, final int layoutGravity) {
    final ViewGroup.LayoutParams lp = view.getLayoutParams();
    if (lp instanceof LinearLayout.LayoutParams) {
      final LinearLayout.LayoutParams params = (LinearLayout.LayoutParams) lp;
      if (params.gravity != layoutGravity) {
        params.gravity = layoutGravity;
        view.setLayoutParams(params);
      }
    } else if (lp instanceof FrameLayout.LayoutParams) {
      final FrameLayout.LayoutParams params = (FrameLayout.LayoutParams) lp;
      if (params.gravity != layoutGravity) {
        params.gravity = layoutGravity;
        view.setLayoutParams(params);
      }
    }
  }

  @Override
  public void onCurrentInputMethodSubtypeChanged(InputMethodSubtype subtype)
  {
    refreshSubtypeImm();
    refresh_current_dictionary();
    refresh_candidates_view();
    _keyboard_layout_view.setKeyboard(current_layout());
  }

  @Override
  public void onUpdateSelection(int oldSelStart, int oldSelEnd, int newSelStart, int newSelEnd, int candidatesStart, int candidatesEnd)
  {
    super.onUpdateSelection(oldSelStart, oldSelEnd, newSelStart, newSelEnd, candidatesStart, candidatesEnd);
    _keyeventhandler.selection_updated(oldSelStart, newSelStart, newSelEnd);
    _keyeventhandler.composing_selection_updated(newSelStart, newSelEnd,
        candidatesStart, candidatesEnd);
    if ((oldSelStart == oldSelEnd) != (newSelStart == newSelEnd))
      _keyboard_layout_view.set_selection_state(newSelStart != newSelEnd);
  }

  @Override
  public void onFinishInputView(boolean finishingInput)
  {
    super.onFinishInputView(finishingInput);
    _keyeventhandler.finished();
    show_pinyin_grid(false);
    _keyboard_layout_view.reset();
  }

  @Override
  public void onSharedPreferenceChanged(SharedPreferences _prefs, String _key)
  {
    refresh_config();
    _keyboard_layout_view.setKeyboard(current_layout());
  }

  @Override
  public boolean onEvaluateFullscreenMode()
  {
    /* Entirely disable fullscreen mode. */
    return false;
  }

  @Override
  public boolean onEvaluateInputViewShown()
  {
    // Since Android 16, this method returns [false] for unknown reasons.
    if (super.onEvaluateInputViewShown())
      return true;
    if (getResources().getConfiguration().hardKeyboardHidden
        == Configuration.HARDKEYBOARDHIDDEN_NO
        && _config.physical_keyboard_hide)
    {
      Logs.debug("Physical keyboard is present");
      return false;
    }
    return true;
  }

  public void launch_dictionaries_activity()
  {
    start_activity(DictionariesActivity.class);
  }

  /** Called from [onClick] attributes. */
  public void launch_dictionaries_activity(View v)
  {
    launch_dictionaries_activity();
  }

  void start_activity(Class cls)
  {
    Intent intent = new Intent(this, cls);
    intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
    startActivity(intent);
  }

  /** Not static */
  public class Receiver implements KeyEventHandler.IReceiver,
         KeyValue.Stateful.Symbol_provider, DictionarySwitcher.Callback
  {
    public void handle_event_key(KeyValue.Event ev)
    {
      switch (ev)
      {
        case CONFIG:
          start_activity(SettingsActivity.class);
          break;

        case SWITCH_TEXT:
          _currentSpecialLayout = null;
          _keyboard_layout_view.setKeyboard(current_layout());
          refresh_candidates_view();
          break;

        case SWITCH_NUMERIC:
          setSpecialLayout(loadNumericLayout());
          break;

        case SWITCH_EMOJI:
          if (_emojiPane == null)
            _emojiPane = (ViewGroup)inflate_view(R.layout.emoji_pane);
          setInputView(_emojiPane);
          break;

        case SWITCH_CLIPBOARD:
          if (_clipboard_pane == null)
            _clipboard_pane = (ViewGroup)inflate_view(R.layout.clipboard_pane);
          setInputView(_clipboard_pane);
          break;

        case SWITCH_BACK_EMOJI:
        case SWITCH_BACK_CLIPBOARD:
          setInputView(_keyboard_container_view);
          break;

        case CHANGE_METHOD_PICKER:
          get_imm().showInputMethodPicker();
          break;

        case CHANGE_METHOD_PREV:
          if (VERSION.SDK_INT < 28)
            get_imm().switchToLastInputMethod(getConnectionToken());
          else
            switchToPreviousInputMethod();
          break;

        case CHANGE_METHOD_NEXT:
          if (VERSION.SDK_INT < 28)
            get_imm().switchToNextInputMethod(getConnectionToken(), false);
          else
            switchToNextInputMethod(false);
          break;

        case ACTION:
          InputConnection conn = getCurrentInputConnection();
          if (conn != null)
            conn.performEditorAction(_config.editor_config.actionId);
          break;

        case SWITCH_FORWARD:
          incrTextLayout(1);
          break;

        case SWITCH_PINYIN:
          toggle_pinyin_layout();
          break;

        case SWITCH_PHRASES:
          show_phrases();
          break;

        case SWITCH_BACKWARD:
          incrTextLayout(-1);
          break;

        case SWITCH_GREEKMATH:
          setSpecialLayout(loadNumpad(R.xml.greekmath));
          break;

        case CAPS_LOCK:
          set_shift_state(true, true);
          break;

        case SWITCH_VOICE_TYPING:
          if (!VoiceImeSwitcher.switch_to_voice_ime(Keyboard2.this, get_imm(),
                Config.globalPrefs()))
            _config.shouldOfferVoiceTyping = false;
          break;

        case SWITCH_VOICE_TYPING_CHOOSER:
          VoiceImeSwitcher.choose_voice_ime(Keyboard2.this, get_imm(),
              Config.globalPrefs());
          break;

        case HIDE_SELF:
          Keyboard2.this.requestHideSelf(0);
          break;

        case CHANGE_DICTIONARY:
          new DictionarySwitcher(Keyboard2.this, _dictionaries, this).choose();
          break;
      }
    }

    public void set_shift_state(boolean state, boolean lock)
    {
      _keyboard_layout_view.set_shift_state(state, lock);
    }

    public void set_compose_pending(boolean pending)
    {
      _keyboard_layout_view.set_compose_pending(pending);
    }

    public void selection_state_changed(boolean selection_is_ongoing)
    {
      _keyboard_layout_view.set_selection_state(selection_is_ongoing);
    }

    public InputConnection getCurrentInputConnection()
    {
      return Keyboard2.this.getCurrentInputConnection();
    }

    public Handler getHandler()
    {
      return _handler;
    }

    public Context get_context()
    {
      return Keyboard2.this;
    }

    public void set_pinyin_candidates(List<PinyinEngine.Candidate> candidates,
        List<String> spellings)
    {
      _pinyin_candidates = candidates;
      _pinyin_spellings = spellings;
      _pinyin_candidates_view.set_candidates(candidates);
      if (candidates.isEmpty())
        show_pinyin_grid(false);
      else if (_pinyin_grid_shown && !_grid_phrases)
        _pinyin_candidates_grid.set_candidates(candidates, spellings,
            grid_row_height(), grid_text_size());
    }

    public void set_suggestions(Suggestions suggestions)
    {
      _candidates_view.set_candidates(suggestions);
    }

    public String provide_stateful_key_symbol(KeyValue.Stateful q)
    {
      switch (q)
      {
        case Complete_first: return _suggestions.suggestions[0];
        case Complete_second: return _suggestions.suggestions[1];
        case Complete_third: return _suggestions.suggestions[2];
        case Complete_emoji: return _suggestions.emoji_suggestion;
      }
      return "";
    }

    public void on_change_dictionary(String dict_name)
    {
      select_dictionary(dict_name);
    }

    public void launch_dictionaries_activity()
    {
      Keyboard2.this.launch_dictionaries_activity();
    }
  }

  private IBinder getConnectionToken()
  {
    return getWindow().getWindow().getAttributes().token;
  }

  private View inflate_view(int layout)
  {
    return View.inflate(new ContextThemeWrapper(this, _config.theme), layout, null);
  }
}
