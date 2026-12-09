package juloo.keyboard2.pinyin;

import android.content.Context;
import android.util.AttributeSet;
import android.util.TypedValue;
import android.view.View;
import android.view.ViewGroup;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import java.util.List;

/** Every candidates in a scrollable grid, shown in place of the keyboard.
    Rows are filled with candidates, longer candidates take more cells.
    On the 9-key layout, the pinyin spellings of the first digits are listed
    in a column on the left. */
public class PinyinCandidatesGrid extends LinearLayout
{
  /** Number of cells in a row. */
  static final int ROW_CELLS = 6;
  /** Width of the spellings column relative to the grid. */
  static final float SPELLINGS_WEIGHT = 0.18f;

  ScrollView _spell_scroll;
  LinearLayout _spells;
  ScrollView _scroll;
  LinearLayout _rows;
  PinyinCandidatesView.Listener _listener = null;

  public PinyinCandidatesGrid(Context context, AttributeSet attrs)
  {
    super(context, attrs);
    setOrientation(HORIZONTAL);
    _spell_scroll = new ScrollView(context);
    _spell_scroll.setVerticalScrollBarEnabled(false);
    _spells = new LinearLayout(context);
    _spells.setOrientation(VERTICAL);
    _spell_scroll.addView(_spells, new ViewGroup.LayoutParams(
          ViewGroup.LayoutParams.MATCH_PARENT,
          ViewGroup.LayoutParams.WRAP_CONTENT));
    _spell_scroll.setVisibility(View.GONE);
    addView(_spell_scroll, new LinearLayout.LayoutParams(0,
          ViewGroup.LayoutParams.MATCH_PARENT, SPELLINGS_WEIGHT));
    _scroll = new ScrollView(context);
    _scroll.setFillViewport(true);
    _rows = new LinearLayout(context);
    _rows.setOrientation(VERTICAL);
    _scroll.addView(_rows, new ViewGroup.LayoutParams(
          ViewGroup.LayoutParams.MATCH_PARENT,
          ViewGroup.LayoutParams.WRAP_CONTENT));
    addView(_scroll, new LinearLayout.LayoutParams(0,
          ViewGroup.LayoutParams.MATCH_PARENT, 1f - SPELLINGS_WEIGHT));
  }

  /** Show the pinyin spellings on the left. Hidden if [spellings] is empty. */
  void set_spellings(List<String> spellings, int row_height, float text_size)
  {
    _spells.removeAllViews();
    LinearLayout.LayoutParams lp =
      (LinearLayout.LayoutParams)_scroll.getLayoutParams();
    if (spellings.isEmpty())
    {
      _spell_scroll.setVisibility(View.GONE);
      lp.weight = 1f;
      _scroll.setLayoutParams(lp);
      return;
    }
    _spell_scroll.setVisibility(View.VISIBLE);
    lp.weight = 1f - SPELLINGS_WEIGHT;
    _scroll.setLayoutParams(lp);
    for (int i = 0; i < spellings.size(); i++)
    {
      TextView v = PinyinCandidatesView.inflate_item(getContext());
      v.setText(spellings.get(i));
      v.setTextSize(TypedValue.COMPLEX_UNIT_PX, text_size * 0.8f);
      v.setAlpha(0.8f);
      final int index = i;
      v.setOnClickListener(new View.OnClickListener() {
        public void onClick(View _v)
        {
          if (_listener != null)
            _listener.pinyin_spelling_selected(index);
        }
      });
      LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(
          ViewGroup.LayoutParams.MATCH_PARENT, row_height);
      p.setMargins(2, 2, 2, 2);
      _spells.addView(v, p);
    }
    _spell_scroll.scrollTo(0, 0);
  }

  public void set_listener(PinyinCandidatesView.Listener l)
  {
    _listener = l;
  }

  /** Number of cells taken by a candidate. */
  static int cells(String text)
  {
    int len = text.codePointCount(0, text.length());
    if (len <= 2) return 1;
    if (len <= 4) return 2;
    if (len <= 6) return 3;
    return ROW_CELLS;
  }

  public void set_candidates(List<PinyinEngine.Candidate> candidates,
      List<String> spellings, int row_height, float text_size)
  {
    set_spellings(spellings, row_height, text_size);
    java.util.ArrayList<String> items = new java.util.ArrayList<String>();
    for (PinyinEngine.Candidate c : candidates)
      items.add(c.text);
    fill_rows(items, row_height, text_size);
  }

  /** Show [items]. The listener receives the index in [items]. */
  public void set_items(List<String> items, int row_height, float text_size)
  {
    set_spellings(java.util.Collections.<String>emptyList(), row_height,
        text_size);
    fill_rows(items, row_height, text_size);
  }

  void fill_rows(List<String> items, int row_height, float text_size)
  {
    _rows.removeAllViews();
    LinearLayout row = null;
    int used = ROW_CELLS;
    for (int i = 0; i < items.size(); i++)
    {
      String text = items.get(i);
      int c = Math.min(cells(text), ROW_CELLS);
      if (used + c > ROW_CELLS)
      {
        row = new LinearLayout(getContext());
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setWeightSum(ROW_CELLS);
        _rows.addView(row, new LinearLayout.LayoutParams(
              ViewGroup.LayoutParams.MATCH_PARENT, row_height));
        used = 0;
      }
      used += c;
      TextView v = PinyinCandidatesView.inflate_item(getContext());
      v.setText(text);
      v.setTextSize(TypedValue.COMPLEX_UNIT_PX, text_size);
      final int index = i;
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
      LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(0,
          ViewGroup.LayoutParams.MATCH_PARENT, c);
      p.setMargins(2, 2, 2, 2);
      row.addView(v, p);
    }
    _scroll.scrollTo(0, 0);
  }
}
