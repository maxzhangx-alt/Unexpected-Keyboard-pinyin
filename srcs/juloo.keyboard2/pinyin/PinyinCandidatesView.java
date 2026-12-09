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

/** A scrollable row of Chinese candidates. */
public class PinyinCandidatesView extends HorizontalScrollView
{
  public static interface OnSelect
  {
    public void pinyin_candidate_selected(int index);
  }

  LinearLayout _row;
  TextView _hint;
  final ArrayList<TextView> _items = new ArrayList<TextView>();
  OnSelect _on_select = null;
  float _text_size = 0f;

  public PinyinCandidatesView(Context context, AttributeSet attrs)
  {
    super(context, attrs);
    setHorizontalScrollBarEnabled(false);
    setFillViewport(true);
    _row = new LinearLayout(context);
    _row.setOrientation(LinearLayout.HORIZONTAL);
    addView(_row, new ViewGroup.LayoutParams(
          ViewGroup.LayoutParams.WRAP_CONTENT,
          ViewGroup.LayoutParams.MATCH_PARENT));
    _hint = (TextView)View.inflate(context, R.layout.pinyin_candidate, null);
    _hint.setText(R.string.pinyin_candidates_hint);
    _hint.setBackground(null);
    _hint.setAlpha(0.5f);
    _row.addView(_hint, item_layout_params());
  }

  public void set_on_select(OnSelect l)
  {
    _on_select = l;
  }

  public void set_candidates(List<PinyinEngine.Candidate> candidates)
  {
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
    scrollTo(0, 0);
  }

  /** Make the row about as high as a keyboard row. */
  public void refresh_config(Config config)
  {
    float row_height =
      config.keyboard_rows_height_pixels * (1 - config.key_vertical_margin);
    ViewGroup.LayoutParams p = getLayoutParams();
    p.height = (int)row_height;
    setLayoutParams(p);
    _text_size = row_height * config.characterSize * config.labelTextSize;
    _hint.setTextSize(TypedValue.COMPLEX_UNIT_PX, _text_size * 0.8f);
    for (TextView v : _items)
      v.setTextSize(TypedValue.COMPLEX_UNIT_PX, _text_size);
  }

  void add_item_view()
  {
    final int index = _items.size();
    TextView v = (TextView)View.inflate(getContext(), R.layout.pinyin_candidate, null);
    if (_text_size > 0f)
      v.setTextSize(TypedValue.COMPLEX_UNIT_PX, _text_size);
    v.setOnClickListener(new View.OnClickListener() {
      public void onClick(View _v)
      {
        if (_on_select != null)
          _on_select.pinyin_candidate_selected(index);
      }
    });
    _items.add(v);
    _row.addView(v, item_layout_params());
  }

  LinearLayout.LayoutParams item_layout_params()
  {
    int gap = getResources().getDimensionPixelSize(R.dimen.candidates_gap);
    int margin_v =
      getResources().getDimensionPixelSize(R.dimen.candidates_margin_vertical);
    LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(
        ViewGroup.LayoutParams.WRAP_CONTENT,
        ViewGroup.LayoutParams.MATCH_PARENT);
    p.setMargins(gap, margin_v, 0, margin_v);
    return p;
  }
}
