package juloo.keyboard2.pinyin;

import android.content.Context;
import android.util.AttributeSet;
import android.util.TypedValue;
import android.view.View;
import android.view.ViewGroup;
import android.widget.HorizontalScrollView;
import android.widget.LinearLayout;
import android.widget.TextView;
import java.util.ArrayList;
import java.util.List;
import juloo.keyboard2.Config;
import juloo.keyboard2.R;

/** A scrollable row of Chinese candidates, with a button on the right to
    show every candidates in a grid ([PinyinCandidatesGrid]). */
public class PinyinCandidatesView extends LinearLayout
{
  public static interface Listener
  {
    public void pinyin_candidate_selected(int index);
    /** The expand button was pressed. */
    public void pinyin_toggle_grid();
    /** The phrases button was pressed. */
    public void pinyin_show_phrases();
    /** A candidate was long pressed. */
    public void pinyin_candidate_long_pressed(int index);
    /** A pinyin spelling was picked, on the 9-key layout. */
    public void pinyin_spelling_selected(int index);
  }

  /** Height of the bar relative to a keyboard row. */
  public static final float BAR_HEIGHT_RATIO = 0.55f;

  HorizontalScrollView _scroll;
  LinearLayout _row;
  TextView _hint;
  TextView _expand;
  final ArrayList<TextView> _items = new ArrayList<TextView>();
  /** Pinyin spellings, shown before the candidates. */
  LinearLayout _spell_row;
  final ArrayList<TextView> _spell_items = new ArrayList<TextView>();
  Listener _listener = null;
  float _text_size = 0f;
  int _bar_height = 0;

  public PinyinCandidatesView(Context context, AttributeSet attrs)
  {
    super(context, attrs);
    setOrientation(HORIZONTAL);
    _scroll = new HorizontalScrollView(context);
    _scroll.setHorizontalScrollBarEnabled(false);
    _scroll.setFillViewport(true);
    addView(_scroll, new LinearLayout.LayoutParams(0,
          ViewGroup.LayoutParams.MATCH_PARENT, 1f));
    _row = new LinearLayout(context);
    _row.setOrientation(HORIZONTAL);
    _scroll.addView(_row, new ViewGroup.LayoutParams(
          ViewGroup.LayoutParams.WRAP_CONTENT,
          ViewGroup.LayoutParams.MATCH_PARENT));
    _hint = inflate_item(context);
    _hint.setText(R.string.pinyin_phrases_button);
    _hint.setOnClickListener(new View.OnClickListener() {
      public void onClick(View _v)
      {
        if (_listener != null)
          _listener.pinyin_show_phrases();
      }
    });
    _row.addView(_hint, item_layout_params());
    _spell_row = new LinearLayout(context);
    _spell_row.setOrientation(HORIZONTAL);
    _row.addView(_spell_row, new LinearLayout.LayoutParams(
          ViewGroup.LayoutParams.WRAP_CONTENT,
          ViewGroup.LayoutParams.MATCH_PARENT));
    _expand = inflate_item(context);
    _expand.setText(EXPAND);
    _expand.setOnClickListener(new View.OnClickListener() {
      public void onClick(View _v)
      {
        if (_listener != null)
          _listener.pinyin_toggle_grid();
      }
    });
    _expand.setVisibility(View.GONE);
    addView(_expand, item_layout_params());
  }

  static final String EXPAND = "▼";
  static final String COLLAPSE = "▲";

  public void set_listener(Listener l)
  {
    _listener = l;
  }

  /** Change the expand button to reflect whether the grid is shown. */
  public void set_grid_shown(boolean shown)
  {
    _expand.setText(shown ? COLLAPSE : EXPAND);
  }

  public int bar_height() { return _bar_height; }
  public float text_size() { return _text_size; }

  public void set_candidates(List<PinyinEngine.Candidate> candidates,
      List<String> spellings)
  {
    int ns = spellings.size();
    while (_spell_items.size() < ns)
      add_spelling_view();
    for (int i = 0; i < _spell_items.size(); i++)
    {
      TextView v = _spell_items.get(i);
      if (i < ns)
      {
        v.setText(spellings.get(i));
        v.setVisibility(View.VISIBLE);
      }
      else
        v.setVisibility(View.GONE);
    }
    _spell_row.setVisibility(ns == 0 ? View.GONE : View.VISIBLE);
    int n = candidates.size();
    while (_items.size() < n)
      add_item_view();
    for (int i = 0; i < _items.size(); i++)
    {
      TextView v = _items.get(i);
      if (i < n)
      {
        v.setText(candidates.get(i).text);
        v.setVisibility(View.VISIBLE);
      }
      else
        v.setVisibility(View.GONE);
    }
    _hint.setVisibility(n == 0 ? View.VISIBLE : View.GONE);
    _expand.setVisibility(n > 1 ? View.VISIBLE : View.GONE);
    _scroll.scrollTo(0, 0);
  }

  public void refresh_config(Config config)
  {
    float row_height =
      config.keyboard_rows_height_pixels * (1 - config.key_vertical_margin);
    _bar_height = (int)(row_height * BAR_HEIGHT_RATIO);
    ViewGroup.LayoutParams p = getLayoutParams();
    p.height = _bar_height;
    setLayoutParams(p);
    _text_size = Math.min(
        row_height * config.characterSize * config.labelTextSize,
        _bar_height * 0.6f);
    _hint.setTextSize(TypedValue.COMPLEX_UNIT_PX, _text_size * 0.8f);
    _expand.setTextSize(TypedValue.COMPLEX_UNIT_PX, _text_size * 0.6f);
    for (TextView v : _items)
      v.setTextSize(TypedValue.COMPLEX_UNIT_PX, _text_size);
    for (TextView v : _spell_items)
      v.setTextSize(TypedValue.COMPLEX_UNIT_PX, _text_size * SPELLING_SIZE);
  }

  static final float SPELLING_SIZE = 0.75f;

  void add_spelling_view()
  {
    final int index = _spell_items.size();
    TextView v = inflate_item(getContext());
    v.setAlpha(0.7f);
    if (_text_size > 0f)
      v.setTextSize(TypedValue.COMPLEX_UNIT_PX, _text_size * SPELLING_SIZE);
    v.setOnClickListener(new View.OnClickListener() {
      public void onClick(View _v)
      {
        if (_listener != null)
          _listener.pinyin_spelling_selected(index);
      }
    });
    _spell_items.add(v);
    _spell_row.addView(v, item_layout_params());
  }

  static TextView inflate_item(Context ctx)
  {
    return (TextView)View.inflate(ctx, R.layout.pinyin_candidate, null);
  }

  void add_item_view()
  {
    final int index = _items.size();
    TextView v = inflate_item(getContext());
    if (_text_size > 0f)
      v.setTextSize(TypedValue.COMPLEX_UNIT_PX, _text_size);
    v.setOnClickListener(new View.OnClickListener() {
      public void onClick(View _v)
      {
        if (_listener != null)
          _listener.pinyin_candidate_selected(index);
      }
    });
    v.setOnLongClickListener(new View.OnLongClickListener() {
      public boolean onLongClick(View _v)
      {
        if (_listener != null)
          _listener.pinyin_candidate_long_pressed(index);
        return true;
      }
    });
    _items.add(v);
    _row.addView(v, item_layout_params());
  }

  LinearLayout.LayoutParams item_layout_params()
  {
    int gap = getResources().getDimensionPixelSize(R.dimen.candidates_gap) / 2;
    LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(
        ViewGroup.LayoutParams.WRAP_CONTENT,
        ViewGroup.LayoutParams.MATCH_PARENT);
    p.setMargins(gap, 0, 0, 0);
    return p;
  }
}
