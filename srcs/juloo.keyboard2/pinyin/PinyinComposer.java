package juloo.keyboard2.pinyin;

import android.content.Context;
import android.os.Handler;
import android.os.SystemClock;
import android.text.InputType;
import android.util.Log;
import android.view.inputmethod.EditorInfo;
import android.view.inputmethod.InputConnection;
import java.io.BufferedReader;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.OutputStreamWriter;
import java.io.Writer;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;

/** Pinyin input: keeps the letters being typed as composing text in the
    editor and converts them into Chinese with [PinyinEngine]. */
public final class PinyinComposer
{
  public static interface Callback
  {
    /** The candidates changed. [candidates] is empty when nothing is being
        composed. */
    public void pinyin_candidates_changed(List<PinyinEngine.Candidate> candidates,
        List<String> spellings);
  }

  static final String DICT_ASSET = "pinyin/dict.txt";
  static final String LEARNED_FILE = "pinyin_learned.txt";
  static final int MAX_CANDIDATES = 100;
  /** Selection updates arriving this soon after an edit of ours are assumed
      to be caused by that edit. */
  static final long OWN_EDIT_DELAY_MS = 300;

  /** Loaded once and shared. [null] until loaded. */
  static volatile PinyinEngine _engine = null;
  static boolean _loading = false;

  final Context _context;
  final Handler _handler;
  final Callback _callback;
  final StringBuilder _input = new StringBuilder();
  List<PinyinEngine.Candidate> _candidates = Collections.emptyList();
  /** Pinyin spellings for the first digits typed on the 9-key layout. */
  List<String> _spellings = Collections.emptyList();
  /** Spellings chosen by the user, as [start, end] positions in [_input].
      They are read as digits again when removed with backspace. */
  ArrayList<int[]> _locked = new ArrayList<int[]>();
  long _last_edit_time = 0;

  public PinyinComposer(Context ctx, Handler h, Callback cb)
  {
    _context = ctx;
    _handler = h;
    _callback = cb;
  }

  /** Whether some input is being composed. */
  public boolean is_composing()
  {
    return _input.length() > 0;
  }

  /** Whether Pinyin input should be used in that editor. */
  public static boolean editor_supports(EditorInfo info)
  {
    if (info == null)
      return false;
    if ((info.inputType & InputType.TYPE_MASK_CLASS) != InputType.TYPE_CLASS_TEXT)
      return false;
    switch (info.inputType & InputType.TYPE_MASK_VARIATION)
    {
      case InputType.TYPE_TEXT_VARIATION_PASSWORD:
      case InputType.TYPE_TEXT_VARIATION_VISIBLE_PASSWORD:
      case InputType.TYPE_TEXT_VARIATION_WEB_PASSWORD:
      case InputType.TYPE_TEXT_VARIATION_URI:
      case InputType.TYPE_TEXT_VARIATION_EMAIL_ADDRESS:
      case InputType.TYPE_TEXT_VARIATION_WEB_EMAIL_ADDRESS:
        return false;
      default:
        return true;
    }
  }

  /** Load the dictionary in the background if not already done. */
  public void load()
  {
    synchronized (PinyinComposer.class)
    {
      if (_engine != null || _loading)
        return;
      _loading = true;
    }
    final Context app_ctx = _context.getApplicationContext();
    new Thread(new Runnable() {
      public void run()
      {
        PinyinEngine engine = null;
        try (InputStream inp = app_ctx.getAssets().open(DICT_ASSET))
        {
          engine = new PinyinEngine(PinyinDict.load(inp));
          load_learned(app_ctx, engine);
        }
        catch (Exception e)
        {
          Log.e("juloo.keyboard2", "Failed to load the pinyin dictionary", e);
        }
        final PinyinEngine e = engine;
        _handler.post(new Runnable() {
          public void run()
          {
            synchronized (PinyinComposer.class)
            {
              _engine = e;
              _loading = false;
            }
            refresh_candidates();
          }
        });
      }
    }, "pinyin-dict").start();
  }

  /** Handle a typed character. Returns [true] if it was consumed. Otherwise,
      the current composition has been committed and the character should be
      sent normally. */
  public boolean typed(char c, InputConnection ic)
  {
    char t9 = PinyinEngine.t9_input(c);
    if (t9 != 0)
    {
      // The separator key isn't consumed when not composing.
      if (t9 == '\'' && !is_composing())
        return false;
      _input.append(t9);
      update_composing(ic);
      return true;
    }
    else if (c >= '0' && c <= '9')
    {
      commit_best(ic);
      return false;
    }
    if (PinyinEngine.is_input_char(c) && (c != '\'' || is_composing()))
    {
      _input.append(c);
      update_composing(ic);
      return true;
    }
    commit_best(ic);
    return false;
  }

  /** Remove the last typed letter. Returns [false] if nothing is being
      composed. */
  public boolean backspace(InputConnection ic)
  {
    if (!is_composing())
      return false;
    int n = _input.length();
    int[] last = _locked.isEmpty() ? null : _locked.get(_locked.size() - 1);
    if (last != null && last[1] == n)
    {
      // Unlock the last chosen spelling, it is read as digits again.
      _locked.remove(_locked.size() - 1);
      for (int i = last[0]; i < last[1]; i++)
        _input.setCharAt(i, PinyinEngine.t9_digit_of(_input.charAt(i)));
    }
    else
      _input.setLength(n - 1);
    update_composing(ic);
    return true;
  }

  /** The user picked a spelling for the first digits. */
  public void select_spelling(int index, InputConnection ic)
  {
    if (index < 0 || index >= _spellings.size())
      return;
    String syl = _spellings.get(index);
    int p = PinyinEngine.t9_spellings_start(_input.toString());
    if (p < 0 || p + syl.length() > _input.length())
      return;
    _input.replace(p, p + syl.length(), syl);
    _locked.add(new int[]{ p, p + syl.length() });
    update_composing(ic);
  }

  /** The text shown in the editor while composing. Digits typed on the 9-key
      layout are shown as the letters of the best conversion. */
  String display_text()
  {
    if (!_candidates.isEmpty() && _candidates.get(0).reading != null)
      return _candidates.get(0).reading;
    return _input.toString();
  }

  /** Commit the best conversion of the whole input. Returns [false] if
      nothing is being composed. */
  public boolean commit_best(InputConnection ic)
  {
    if (!is_composing())
      return false;
    if (!_candidates.isEmpty() && _candidates.get(0).consumed >= _input.length())
      select(0, ic);
    else
      commit_raw(ic);
    return true;
  }

  /** Commit the letters as they were typed. Returns [false] if nothing is
      being composed. */
  public boolean commit_raw(InputConnection ic)
  {
    if (!is_composing())
      return false;
    String raw = display_text();
    clear_input();
    mark_edit();
    if (ic != null)
      ic.commitText(raw, 1);
    refresh_candidates();
    return true;
  }

  /** Discard the composition. */
  public void cancel(InputConnection ic)
  {
    if (!is_composing())
      return;
    clear_input();
    mark_edit();
    if (ic != null)
      ic.commitText("", 1);
    refresh_candidates();
  }

  /** The user picked a candidate in the candidates view. */
  public void select(int index, InputConnection ic)
  {
    if (index < 0 || index >= _candidates.size())
      return;
    PinyinEngine.Candidate c = _candidates.get(index);
    PinyinEngine engine = _engine;
    if (engine != null)
    {
      engine.learn(c);
      save_learned();
    }
    int removed = Math.min(c.consumed, _input.length());
    while (removed < _input.length() && _input.charAt(removed) == '\'')
      removed++;
    _input.delete(0, removed);
    shift_locked(removed);
    mark_edit();
    refresh_candidates();
    if (ic != null)
    {
      ic.beginBatchEdit();
      ic.commitText(c.text, 1);
      if (is_composing())
        ic.setComposingText(display_text(), 1);
      ic.endBatchEdit();
    }
  }

  /** The user long pressed a candidate to forget it. Returns the candidate
      or [null] if it can't be forgotten. [was_learned] receives whether the
      word had been learned. */
  public PinyinEngine.Candidate forget(int index, boolean[] was_learned)
  {
    PinyinEngine engine = _engine;
    if (engine == null || index < 0 || index >= _candidates.size())
      return null;
    PinyinEngine.Candidate c = _candidates.get(index);
    if (c.entry < 0) // A sentence, not a word
      return null;
    was_learned[0] = engine.forget(c);
    save_learned();
    refresh_candidates();
    return c;
  }

  /** The editor might have changed the text or the cursor might have been
      moved by the user. */
  public void selection_updated(int new_sel_start, int new_sel_end,
      int candidates_start, int candidates_end, InputConnection ic)
  {
    if (!is_composing())
      return;
    if (SystemClock.uptimeMillis() - _last_edit_time < OWN_EDIT_DELAY_MS)
      return;
    if (candidates_start < 0)
    {
      // The editor dropped the composition.
      clear_input();
      refresh_candidates();
    }
    else if (new_sel_start != new_sel_end || new_sel_end != candidates_end)
    {
      // The cursor moved away from the composition. Keep the letters.
      clear_input();
      if (ic != null)
        ic.finishComposingText();
      refresh_candidates();
    }
  }

  /** Editing stopped or the input method is no longer active. Keep what was
      typed. */
  public void finish(InputConnection ic)
  {
    if (!is_composing())
      return;
    clear_input();
    if (ic != null)
      ic.finishComposingText();
    refresh_candidates();
  }

  /** Input when the delete slider started. */
  String _slider_saved = null;
  ArrayList<int[]> _slider_saved_locked = null;

  /** The delete slider started on the composition. Returns the number of
      letters that can be removed. */
  public int slider_start()
  {
    _slider_saved = _input.toString();
    _slider_saved_locked = new ArrayList<int[]>(_locked);
    return _slider_saved.length();
  }

  /** Remove [count] letters from the end of the input as it was when the
      slider started. */
  public void slider_set(int count, InputConnection ic)
  {
    if (_slider_saved == null)
      return;
    int keep = Math.max(0, _slider_saved.length() - count);
    clear_input();
    _input.append(_slider_saved, 0, keep);
    for (int[] l : _slider_saved_locked)
      if (l[1] <= keep)
        _locked.add(l);
    update_composing(ic);
  }

  public void slider_end()
  {
    _slider_saved = null;
    _slider_saved_locked = null;
  }

  void clear_input()
  {
    _input.setLength(0);
    _locked.clear();
  }

  /** The first [n] characters of the input were removed. */
  void shift_locked(int n)
  {
    ArrayList<int[]> l = new ArrayList<int[]>();
    for (int[] r : _locked)
      if (r[0] >= n)
        l.add(new int[]{ r[0] - n, r[1] - n });
    _locked = l;
  }

  /** Forget the composition without touching the editor. */
  public void reset()
  {
    clear_input();
    refresh_candidates();
  }

  void update_composing(InputConnection ic)
  {
    mark_edit();
    refresh_candidates();
    if (ic != null)
    {
      if (is_composing())
        ic.setComposingText(display_text(), 1);
      else
        ic.commitText("", 1);
    }
  }

  void mark_edit()
  {
    _last_edit_time = SystemClock.uptimeMillis();
  }

  void refresh_candidates()
  {
    PinyinEngine engine = _engine;
    _spellings = Collections.emptyList();
    if (!is_composing())
      _candidates = Collections.emptyList();
    else if (engine == null)
      _candidates = Collections.emptyList();
    else
    {
      juloo.keyboard2.Config conf = juloo.keyboard2.Config.globalConfig();
      if (conf != null && conf.pinyin_fuzzy != null)
        engine.set_options(conf.pinyin_fuzzy, conf.pinyin_correction);
      String input = _input.toString();
      _candidates = engine.query(input, MAX_CANDIDATES);
      if (PinyinEngine.has_t9(input))
        _spellings = engine.t9_spellings(input,
            _candidates.isEmpty() ? null : _candidates.get(0).reading);
    }
    _callback.pinyin_candidates_changed(_candidates, _spellings);
  }

  void save_learned()
  {
    PinyinEngine engine = _engine;
    if (engine == null || _context == null)
      return;
    File f = new File(_context.getFilesDir(), LEARNED_FILE);
    try (Writer w = new OutputStreamWriter(new FileOutputStream(f),
          StandardCharsets.UTF_8))
    {
      for (Map.Entry<String, Integer> e : engine.learned().entrySet())
        w.write(e.getKey() + "\t" + e.getValue() + "\n");
    }
    catch (Exception e)
    {
      // Storage might not be available before the device is unlocked.
    }
  }

  static void load_learned(Context ctx, PinyinEngine engine)
  {
    File f = new File(ctx.getFilesDir(), LEARNED_FILE);
    if (!f.exists())
      return;
    try (BufferedReader r = new BufferedReader(new InputStreamReader(
            new FileInputStream(f), StandardCharsets.UTF_8)))
    {
      String line;
      while ((line = r.readLine()) != null)
      {
        int t = line.indexOf('\t');
        if (t > 0)
          engine.set_learned(line.substring(0, t),
              Integer.parseInt(line.substring(t + 1).trim()));
      }
    }
    catch (Exception e) {}
  }
}
