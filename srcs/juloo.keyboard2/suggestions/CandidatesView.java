package juloo.keyboard2.suggestions;

import android.content.Context;
import android.os.Build.VERSION;
import android.text.InputType;
import android.util.AttributeSet;
import android.util.TypedValue;
import android.view.View;
import android.view.ViewGroup;
import android.view.inputmethod.EditorInfo;
import android.widget.HorizontalScrollView;
import android.widget.LinearLayout;
import android.widget.TextView;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import juloo.keyboard2.Config;
import juloo.keyboard2.KeyValue;
import juloo.keyboard2.Pointers;
import juloo.keyboard2.R;
import juloo.keyboard2.dict.SupportedDictionaries;

public class CandidatesView extends LinearLayout
{
  /** Suggestions currently visible, best first. */
  final ArrayList<String> _items = new ArrayList<String>();
  String _emoji_item = null;

  /** Text views showing the suggestions, in a scrollable row. There might be
      more views than suggestions, the extra views are [GONE]. */
  final ArrayList<TextView> _item_views = new ArrayList<TextView>();
  LinearLayout _row;
  HorizontalScrollView _scroll;
  TextView _emoji_view;
  float _text_size = 0f;

  /** Message when no dictionary is installed. Visible when no candidates are
      shown. Might be [null]. */
  View _status_no_dict = null;

  View _dictionary_switch_button;
  boolean should_show_dictionary_switch = false;

  TextView _lang_name_view;

  public CandidatesView(Context context, AttributeSet attrs)
  {
    super(context, attrs);
  }

  @Override
  protected void onFinishInflate()
  {
    super.onFinishInflate();
    _row = (LinearLayout)findViewById(R.id.candidates_row);
    _scroll = (HorizontalScrollView)findViewById(R.id.candidates_scroll);
    _emoji_view = (TextView)findViewById(R.id.candidates_emoji);
    _emoji_view.setOnClickListener(new View.OnClickListener()
        {
          @Override
          public void onClick(View _v)
          {
            if (_emoji_item != null)
              Config.globalConfig().handler.suggestion_entered(_emoji_item);
          }
        });
    _emoji_view.setVisibility(View.GONE);
    setup_dictionary_switch_button();
    _lang_name_view = (TextView)findViewById(R.id.candidates_lang_name);
  }

  public void set_candidates(Suggestions s)
  {
    _items.clear();
    for (int i = 0; i < s.count; i++)
      if (s.suggestions[i] != null && !_items.contains(s.suggestions[i]))
        _items.add(s.suggestions[i]);
    int n = _items.size();
    _emoji_item = s.emoji_suggestion;
    // Hide the status message when showing candidates.
    if (n != 0 && _status_no_dict != null)
      _status_no_dict.setVisibility(View.GONE);
    while (_item_views.size() < n)
      add_item_view();
    for (int i = 0; i < _item_views.size(); i++)
    {
      TextView v = _item_views.get(i);
      if (i < n)
      {
        v.setText(_items.get(i));
        v.setVisibility(View.VISIBLE);
      }
      else
        v.setVisibility(View.GONE);
    }
    if (_emoji_item != null)
    {
      _emoji_view.setText(_emoji_item);
      _emoji_view.setVisibility(View.VISIBLE);
    }
    else
      _emoji_view.setVisibility(View.GONE);
    _scroll.scrollTo(0, 0);
    int dict_vis =
      (should_show_dictionary_switch && n == 0) ? View.VISIBLE : View.GONE;
    _dictionary_switch_button.setVisibility(dict_vis);
    _lang_name_view.setVisibility(dict_vis);
  }

  void add_item_view()
  {
    final int index = _item_views.size();
    TextView v = (TextView)View.inflate(getContext(), R.layout.pinyin_candidate, null);
    if (_text_size > 0f)
      v.setTextSize(TypedValue.COMPLEX_UNIT_PX, _text_size);
    v.setOnClickListener(new View.OnClickListener()
        {
          @Override
          public void onClick(View _v)
          {
            if (index < _items.size())
              Config.globalConfig().handler.suggestion_entered(_items.get(index));
          }
        });
    int gap = getResources().getDimensionPixelSize(R.dimen.candidates_gap) / 2;
    LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(
        ViewGroup.LayoutParams.WRAP_CONTENT,
        ViewGroup.LayoutParams.MATCH_PARENT);
    p.setMargins(gap, 0, 0, 0);
    _item_views.add(v);
    _row.addView(v, p);
  }

  void clear_candidates()
  {
    _items.clear();
    _emoji_item = null;
    for (TextView v : _item_views)
      v.setVisibility(View.GONE);
    _emoji_view.setVisibility(View.GONE);
  }

  public void refresh_config(Config config)
  {
    clear_candidates();
    // The status message indicates whether the dictionaries should be
    // installed.
    if (config.current_dictionary == null)
      inflate_status_no_dict(config);
    else if (_status_no_dict != null)
      _status_no_dict.setVisibility(View.GONE);
    should_show_dictionary_switch = config.should_show_dictionary_switch;
    set_sizes(config);
    SupportedDictionaries sd = SupportedDictionaries.get(getResources());
    if (config.current_dictionary_name == null)
      _lang_name_view.setText(R.string.dictionary_switcher_title);
    else
      _lang_name_view.setText(
          sd.get_display_name(config.current_dictionary_name));
  }

  /** Set the height of the suggestion row and the text size. */
  void set_sizes(Config config)
  {
    // Thinner than a keyboard row, like the pinyin candidates bar.
    float row_height = config.keyboard_rows_height_pixels * (1 - config.key_vertical_margin);
    int bar_height = (int)(row_height
        * juloo.keyboard2.pinyin.PinyinCandidatesView.BAR_HEIGHT_RATIO);
    ViewGroup.MarginLayoutParams p =
      (ViewGroup.MarginLayoutParams)getLayoutParams();
    p.height = bar_height;
    setLayoutParams(p);
    // Match the size of labels on the keyboard, if it fits.
    _text_size = Math.min(
        row_height * config.characterSize * config.labelTextSize,
        bar_height * 0.6f);
    for (TextView v : _item_views)
      v.setTextSize(TypedValue.COMPLEX_UNIT_PX, _text_size);
    ViewGroup.LayoutParams ep = _emoji_view.getLayoutParams();
    ep.width = bar_height;
    ep.height = bar_height;
    _emoji_view.setLayoutParams(ep);
    _emoji_view.setTextSize(TypedValue.COMPLEX_UNIT_PX, _text_size);
  }

  void inflate_status_no_dict(Config config)
  {
    if (_status_no_dict == null)
    {
      _status_no_dict = View.inflate(getContext(),
          R.layout.candidates_status_no_dict, null);
      addView(_status_no_dict);
    }
    Locale current_locale = (config.device_locales.default_ != null) ?
      Locale.forLanguageTag(config.device_locales.default_.lang_tag) : null;
    TextView tv = _status_no_dict.findViewById(android.R.id.text1);
    if (tv != null && current_locale != null)
      tv.setText(getResources().getString(
            R.string.candidates_status_click_to_install,
            current_locale.getDisplayName()));
    _status_no_dict.setVisibility(View.VISIBLE);
  }

  void setup_dictionary_switch_button()
  {
    _dictionary_switch_button = findViewById(R.id.dictionary_switch);
    _dictionary_switch_button.setOnClickListener(new View.OnClickListener()
        {
          @Override
          public void onClick(View _v)
          {
            Config.globalConfig().handler.key_up(
                KeyValue.getKeyByName("change_dictionary"),
                Pointers.Modifiers.EMPTY);
          }
        });
  }

  /** Whether the candidates view should be shown for a given editor. */
  public static boolean should_show(EditorInfo info)
  {
    int variation = info.inputType & InputType.TYPE_MASK_VARIATION;
    int flags = info.inputType & InputType.TYPE_MASK_FLAGS;
    switch (info.inputType & InputType.TYPE_MASK_CLASS)
    {
      case InputType.TYPE_CLASS_TEXT:
        switch (variation)
        {
          case InputType.TYPE_TEXT_VARIATION_PASSWORD:
          case InputType.TYPE_TEXT_VARIATION_VISIBLE_PASSWORD:
          case InputType.TYPE_TEXT_VARIATION_WEB_PASSWORD:
            return false;
          default:
            /* Editor requested that we don't show suggestions. Enable
               suggestions anyway when the flags [NO_SUGGESTIONS] and
               [AUTO_CORRECT] are present at the same time. This happens with
               Google Keep. */
            if ((flags &
                  (InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS
                   | InputType.TYPE_TEXT_FLAG_AUTO_CORRECT))
                == InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS)
              return false;
            return true;
        }
      case InputType.TYPE_CLASS_NUMBER:
        // Beware of TYPE_NUMBER_VARIATION_PASSWORD
        return false;
      default: return false;
    }
  }
}
