package juloo.keyboard2.pinyin;

import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/** Convert Pinyin input into Chinese candidates.

    The input is split into tokens. A token is either a full syllable
    ("zhong"), an abbreviation made of an initial ("zh" or "z", matching every
    syllable starting with it), or an incomplete syllable ("zho"). Splitting
    can be forced with an apostrophe ("xi'an").

    Dictionary words matching a sequence of tokens are looked up by narrowing
    the sorted entries of [PinyinDict] one syllable at a time. The best
    conversion of the whole input (a "sentence") is computed by dynamic
    programming over the input positions. */
public final class PinyinEngine
{
  public static final class Candidate
  {
    /** The text to commit. */
    public final String text;
    /** Number of characters of the input converted by this candidate. */
    public final int consumed;
    /** Dictionary entry or [-1] for a sentence. */
    final int entry;
    final double score;

    Candidate(String t, int c, int e, double s)
    {
      text = t; consumed = c; entry = e; score = s;
    }

    @Override
    public String toString() { return text; }
  }

  /** Cost of using one more word in a sentence. Favors long words. */
  static final double WORD_COST = 21.;
  /** Extra cost of single character words in a sentence. */
  static final double SINGLE_CHAR_COST = 3.;
  /** Cost of a token that is an abbreviation ("zh") or an incomplete
      syllable. */
  static final double ABBREV_COST = 4.;
  /** Cost of a character of the input that couldn't be converted. */
  static final double UNCONVERTED_COST = 100.;
  /** Weight of the user's selection history. */
  static final double LEARN_WEIGHT = 2.5;
  /** Penalty of a word the user asked to forget. */
  static final double FORGOTTEN_COST = 6.;
  /** Longest word considered, in syllables. */
  static final int MAX_WORD_SYLLABLES = 8;
  /** Cost of a syllable read with a fuzzy rule ("zong" read as "zhong"). */
  static final double FUZZY_COST = 2.5;
  /** Cost of a syllable with a corrected typo ("zhogn" read as "zhong"). */
  static final double CORRECTION_COST = 3.;
  /** Cost of a syllable with two swapped letters ("xei" read as "xie"). */
  static final double TRANSPOSITION_COST = 4.;

  /** Fuzzy rules that can be enabled with [set_options]. Each rule makes two
      initials or two finals equivalent. */
  public static final String[] FUZZY_RULES = {
    "z_zh", "c_ch", "s_sh", "n_l", "f_h", "r_l", "an_ang", "en_eng", "in_ing"
  };

  Set<String> _fuzzy = Collections.emptySet();
  boolean _correct = true;

  /** [fuzzy] contains the enabled rules from [FUZZY_RULES]. [correct]
      enables the correction of common typos. */
  public void set_options(Set<String> fuzzy, boolean correct)
  {
    _fuzzy = (fuzzy == null) ? Collections.<String>emptySet() : fuzzy;
    _correct = correct;
  }

  final PinyinDict _dict;
  /** Number of times the user selected a word. */
  final HashMap<String, Integer> _learned = new HashMap<String, Integer>();

  public PinyinEngine(PinyinDict dict)
  {
    _dict = dict;
  }

  /** The user picked [c]. It will rank higher next time. */
  public void learn(Candidate c)
  {
    if (c.entry < 0)
      return;
    Integer n = _learned.get(c.text);
    _learned.put(c.text, (n == null || n < 0) ? 1 : n + 1);
  }

  /** The user asked to forget [c]. If it was learned, the history is
      removed. Otherwise, the word is ranked lower. Returns [true] if the
      word was learned before. */
  public boolean forget(Candidate c)
  {
    Integer n = _learned.get(c.text);
    if (n != null && n > 0)
    {
      _learned.remove(c.text);
      return true;
    }
    _learned.put(c.text, -1);
    return false;
  }

  public Map<String, Integer> learned() { return _learned; }

  public void set_learned(String word, int count)
  {
    _learned.put(word, count);
  }

  /** Whether [c] can be typed as part of a pinyin input. */
  public static boolean is_input_char(char c)
  {
    return (c >= 'a' && c <= 'z') || c == '\'';
  }

  /** Candidates for [input], best first. The first candidate converts the
      whole input. */
  public List<Candidate> query(String input, int max_candidates)
  {
    int n = input.length();
    ArrayList<Candidate> result = new ArrayList<Candidate>();
    if (n == 0)
      return result;
    Token[][] tokens = new Token[n][];
    for (int i = 0; i < n; i++)
      tokens[i] = tokens_at(input, i);
    // Dynamic programming over input positions. [best_*[j]] describes the best
    // conversion of [input[0..j)].
    double[] best_score = new double[n + 1];
    int[] best_from = new int[n + 1];
    String[] best_text = new String[n + 1];
    for (int j = 1; j <= n; j++)
      best_score[j] = Double.NEGATIVE_INFINITY;
    best_score[0] = 0.;
    ArrayList<Edge> words_at_start = new ArrayList<Edge>();
    for (int i = 0; i < n; i++)
    {
      if (best_score[i] == Double.NEGATIVE_INFINITY)
        continue;
      if (input.charAt(i) == '\'')
      {
        relax(best_score, best_from, best_text, i, i + 1, best_score[i], "");
        continue;
      }
      // Fallback for characters that can't be converted.
      relax(best_score, best_from, best_text, i, i + 1,
          best_score[i] - UNCONVERTED_COST, input.substring(i, i + 1));
      ArrayList<Edge> edges = new ArrayList<Edge>();
      lookup(tokens, i, i, 0, 0, _dict.count, 0., i == 0, edges);
      if (i == 0)
        words_at_start = edges;
      for (Edge e : edges)
      {
        double s = sentence_score(e);
        relax(best_score, best_from, best_text, i, e.end, best_score[i] + s,
            _dict.words[e.entry]);
      }
    }
    // The sentence.
    int sentence_words = 0;
    StringBuilder sentence = new StringBuilder();
    for (int j = n; j > 0; j = best_from[j])
    {
      sentence.insert(0, best_text[j]);
      if (!best_text[j].isEmpty())
        sentence_words++;
    }
    // Word candidates for the beginning of the input.
    ArrayList<Candidate> words = new ArrayList<Candidate>();
    HashMap<String, Candidate> seen = new HashMap<String, Candidate>();
    for (Edge e : words_at_start)
    {
      String w = _dict.words[e.entry];
      Candidate c = new Candidate(w, e.end, e.entry, word_score(e));
      Candidate prev = seen.get(w);
      if (prev != null && better(prev, c))
        continue;
      seen.put(w, c);
    }
    words.addAll(seen.values());
    Collections.sort(words, new Comparator<Candidate>() {
      public int compare(Candidate a, Candidate b)
      {
        if (a.consumed != b.consumed)
          return b.consumed - a.consumed;
        return Double.compare(b.score, a.score);
      }
    });
    boolean has_full_word = !words.isEmpty() && words.get(0).consumed == n;
    if (sentence_words > 1 || !has_full_word)
      result.add(new Candidate(sentence.toString(), n, -1, best_score[n]));
    for (Candidate c : words)
    {
      if (result.size() >= max_candidates)
        break;
      if (c.text.equals(result.isEmpty() ? null : result.get(0).text))
        continue;
      result.add(c);
    }
    return result;
  }

  static boolean better(Candidate a, Candidate b)
  {
    if (a.consumed != b.consumed)
      return a.consumed > b.consumed;
    return a.score >= b.score;
  }

  static void relax(double[] score, int[] from, String[] text, int i, int j,
      double s, String t)
  {
    if (s > score[j])
    {
      score[j] = s;
      from[j] = i;
      text[j] = t;
    }
  }

  double word_score(Edge e)
  {
    double s = Math.log(_dict.weights[e.entry] + 1.) - e.cost;
    Integer learned = _learned.get(_dict.words[e.entry]);
    if (learned != null)
    {
      if (learned > 0)
        s += LEARN_WEIGHT * Math.log(1. + learned);
      else
        s -= FORGOTTEN_COST;
    }
    return s;
  }

  double sentence_score(Edge e)
  {
    double s = word_score(e) - WORD_COST;
    if (_dict.length(e.entry) == 1)
      s -= SINGLE_CHAR_COST;
    return s;
  }

  /** A dictionary entry matching [input[start..end)]. */
  static final class Edge
  {
    final int end;
    final int entry;
    final double cost;
    Edge(int end_, int entry_, double cost_)
    {
      end = end_; entry = entry_; cost = cost_;
    }
  }

  /** Find the entries matching the input starting at [start]. The entries in
      [a, b) all have the same [depth] first syllables and these match the
      tokens up to input position [pos]. When [all] is false, only the best
      entry for each token sequence is added. */
  void lookup(Token[][] tokens, int start, int pos, int depth, int a, int b,
      double cost, boolean all, ArrayList<Edge> out)
  {
    if (depth > 0)
    {
      // Entries of exactly [depth] syllables are at the beginning of the
      // range, sorted by decreasing weight.
      int words_end = _dict.lower_bound(a, b, depth, 0);
      int lim = all ? words_end : Math.min(words_end, a + 3);
      for (int e = a; e < lim; e++)
        out.add(new Edge(pos, e, cost));
    }
    int n = tokens.length;
    while (pos < n && tokens[pos] == null) // Skip apostrophes
      pos++;
    if (pos >= n || depth >= MAX_WORD_SYLLABLES)
      return;
    for (Token t : tokens[pos])
    {
      int s = _dict.lower_bound(a, b, depth, t.lo);
      int u = _dict.lower_bound(s, b, depth, t.hi + 1);
      // Split the range by the actual syllable at [depth].
      while (s < u)
      {
        int id = _dict.syllable(s, depth);
        int next = _dict.lower_bound(s, u, depth, id + 1);
        lookup(tokens, start, t.end, depth + 1, s, next, cost + t.cost, all,
            out);
        s = next;
      }
    }
  }

  /** A way of reading the input at a given position: matches the syllables
      [lo] to [hi] (inclusive) and ends at input position [end]. */
  static final class Token
  {
    final int lo;
    final int hi;
    final int end;
    final double cost;
    Token(int lo_, int hi_, int end_, double cost_)
    {
      lo = lo_; hi = hi_; end = end_; cost = cost_;
    }
  }

  static final Token[] NO_TOKENS = new Token[0];

  /** The tokens starting at [pos] or [null] for an apostrophe. */
  Token[] tokens_at(String input, int pos)
  {
    char c = input.charAt(pos);
    if (c == '\'')
      return null;
    if (c < 'a' || c > 'z')
      return NO_TOKENS;
    int seg_end = pos;
    while (seg_end < input.length() && input.charAt(seg_end) >= 'a'
        && input.charAt(seg_end) <= 'z')
      seg_end++;
    ArrayList<Token> ts = new ArrayList<Token>();
    // Full syllables
    int max_len = Math.min(_dict.max_syllable_len, seg_end - pos);
    for (int len = 1; len <= max_len; len++)
    {
      int id = _dict.syllable_id(input.substring(pos, pos + len));
      if (id >= 0)
        ts.add(new Token(id, id, pos + len, 0.));
    }
    // Fuzzy rules and corrections.
    if (!_fuzzy.isEmpty() || _correct)
    {
      int max_alt = Math.min(_dict.max_syllable_len + 1, seg_end - pos);
      for (int len = 1; len <= max_alt; len++)
      {
        String s = input.substring(pos, pos + len);
        for (Map.Entry<String, Double> v : alternatives(s).entrySet())
        {
          int id = _dict.syllable_id(v.getKey());
          if (id >= 0 && !has_token(ts, id, pos + len))
            ts.add(new Token(id, id, pos + len, v.getValue()));
        }
      }
    }
    // Incomplete syllable at the end of a segment.
    String rest = input.substring(pos, seg_end);
    if (rest.length() <= _dict.max_syllable_len
        && _dict.syllable_id(rest) < 0)
    {
      int[] r = _dict.syllable_range(rest);
      if (r != null)
        ts.add(new Token(r[0], r[1], seg_end, ABBREV_COST));
    }
    // Abbreviation: an initial not followed by a vowel.
    if (is_initial(c))
    {
      int ini_end = pos + 1;
      if ((c == 'z' || c == 'c' || c == 's') && ini_end < seg_end
          && input.charAt(ini_end) == 'h')
        ini_end++;
      if (ini_end < seg_end && !is_vowel(input.charAt(ini_end)))
      {
        int[] r = _dict.syllable_range(input.substring(pos, ini_end));
        if (r != null)
          ts.add(new Token(r[0], r[1], ini_end, ABBREV_COST));
      }
    }
    return ts.toArray(NO_TOKENS);
  }

  static boolean has_token(List<Token> ts, int id, int end)
  {
    for (Token t : ts)
      if (t.lo == id && t.hi == id && t.end == end)
        return true;
    return false;
  }

  /** Other spellings of [s] according to the enabled fuzzy rules and
      corrections, with their cost. Might contain invalid syllables. */
  Map<String, Double> alternatives(String s)
  {
    HashMap<String, Double> out = new HashMap<String, Double>();
    // Corrections first, the fuzzy rules apply to the corrected spellings.
    HashMap<String, Double> bases = new HashMap<String, Double>();
    bases.put(s, 0.);
    if (_correct)
    {
      for (String c : corrections(s))
        bases.put(c, CORRECTION_COST);
      // Two adjacent letters swapped, only for invalid syllables.
      if (s.length() >= 2 && _dict.syllable_id(s) < 0)
        for (int i = 0; i + 1 < s.length(); i++)
        {
          if (s.charAt(i) == s.charAt(i + 1))
            continue;
          String t = s.substring(0, i) + s.charAt(i + 1) + s.charAt(i)
            + s.substring(i + 2);
          if (_dict.syllable_id(t) >= 0 && !bases.containsKey(t))
            bases.put(t, TRANSPOSITION_COST);
        }
    }
    for (Map.Entry<String, Double> b : bases.entrySet())
    {
      String base = b.getKey();
      for (String ini : fuzzy_initials(base))
        for (String fin : fuzzy_finals(ini))
        {
          double cost = b.getValue();
          if (!fin.equals(base))
            cost += FUZZY_COST;
          if (fin.equals(s))
            continue;
          Double prev = out.get(fin);
          if (prev == null || prev > cost)
            out.put(fin, cost);
        }
    }
    return out;
  }

  /** [s] and its variants with fuzzy initials. */
  List<String> fuzzy_initials(String s)
  {
    ArrayList<String> r = new ArrayList<String>();
    r.add(s);
    if (s.isEmpty())
      return r;
    char c = s.charAt(0);
    boolean h = s.length() > 1 && s.charAt(1) == 'h';
    if ((c == 'z' || c == 'c' || c == 's') && _fuzzy.contains(c + "_" + c + "h"))
      r.add(h ? s.substring(0, 1) + s.substring(2) : c + "h" + s.substring(1));
    String rest = s.substring(1);
    if (c == 'n' && _fuzzy.contains("n_l")) r.add("l" + rest);
    if (c == 'l' && _fuzzy.contains("n_l")) r.add("n" + rest);
    if (c == 'f' && _fuzzy.contains("f_h")) r.add("h" + rest);
    if (c == 'h' && _fuzzy.contains("f_h")) r.add("f" + rest);
    if (c == 'r' && _fuzzy.contains("r_l")) r.add("l" + rest);
    if (c == 'l' && _fuzzy.contains("r_l")) r.add("r" + rest);
    return r;
  }

  /** [s] and its variants with fuzzy finals. */
  List<String> fuzzy_finals(String s)
  {
    ArrayList<String> r = new ArrayList<String>();
    r.add(s);
    for (String v : new String[]{ "an", "en", "in" })
    {
      if (!_fuzzy.contains(v + "_" + v + "g"))
        continue;
      if (s.endsWith(v + "g"))
        r.add(s.substring(0, s.length() - 1));
      else if (s.endsWith(v))
        r.add(s + "g");
    }
    return r;
  }

  /** Corrections of common typos in [s]. */
  static List<String> corrections(String s)
  {
    ArrayList<String> r = new ArrayList<String>();
    int n = s.length();
    if (n >= 3 && s.endsWith("gn")) // zhogn → zhong
      r.add(s.substring(0, n - 2) + "ng");
    if (s.endsWith("ion")) // xion → xiong
      r.add(s + "g");
    if (s.endsWith("uen")) r.add(s.substring(0, n - 3) + "un");
    if (s.endsWith("iou")) r.add(s.substring(0, n - 3) + "iu");
    if (s.endsWith("uei")) r.add(s.substring(0, n - 3) + "ui");
    if (n >= 2)
    {
      char c = s.charAt(0);
      // ü is written u after j, q, x, y and v after n, l.
      if ((c == 'j' || c == 'q' || c == 'x' || c == 'y') && s.charAt(1) == 'v')
        r.add(c + "u" + s.substring(2));
      if ((c == 'n' || c == 'l') && s.startsWith("ue", 1))
        r.add(c + "ve" + s.substring(3));
    }
    return r;
  }

  static boolean is_vowel(char c)
  {
    return c == 'a' || c == 'e' || c == 'i' || c == 'o' || c == 'u'
      || c == 'v';
  }

  static boolean is_initial(char c)
  {
    return c >= 'a' && c <= 'z' && !is_vowel(c);
  }
}
