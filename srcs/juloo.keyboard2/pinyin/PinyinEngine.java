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
    /** For the first candidate of an input containing T9 digits: the pinyin
        spelling of the input, to be shown while composing. [null]
        otherwise. */
    public String reading = null;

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
    build_t9();
  }

  /** The 9-key layout sends these characters: [T9_KEY_BASE + d] for the key
      of digit [d]. The key "1" is the syllable separator. */
  public static final char T9_KEY_BASE = '\uE100';
  static final String[] T9_LETTERS = {
    "", "'", "abc", "def", "ghi", "jkl", "mno", "pqrs", "tuv", "wxyz" };

  /** The input character for a key of the 9-key layout or [0] if [c] isn't
      sent by such a key. Digits from [2] to [9] stand for their letters. */
  public static char t9_input(char c)
  {
    int d = c - T9_KEY_BASE;
    if (d < 1 || d > 9)
      return 0;
    return (d == 1) ? '\'' : (char)('0' + d);
  }

  static boolean is_t9_digit(char c)
  {
    return c >= '2' && c <= '9';
  }

  public static char t9_digit_of(char letter)
  {
    for (int d = 2; d <= 9; d++)
      if (T9_LETTERS[d].indexOf(letter) >= 0)
        return (char)('0' + d);
    return 0;
  }

  /** Whether [input] contains T9 digits. */
  public static boolean has_t9(CharSequence input)
  {
    for (int i = 0; i < input.length(); i++)
      if (is_t9_digit(input.charAt(i)))
        return true;
    return false;
  }

  /** Syllables matching a digit sequence exactly, as ranges of ids
      [lo0, hi0, lo1, hi1, ...]. */
  final HashMap<String, int[]> _t9_exact = new HashMap<String, int[]>();
  /** Syllables longer than a digit sequence and starting with it. */
  final HashMap<String, int[]> _t9_longer = new HashMap<String, int[]>();
  /** Ids of the syllables matching a digit sequence exactly, most frequent
      first. */
  final HashMap<String, int[]> _t9_by_freq = new HashMap<String, int[]>();

  void build_t9()
  {
    int ns = _dict.syllables.length;
    final double[] freq = new double[ns];
    for (int e = 0; e < _dict.count; e++)
      if (_dict.length(e) == 1)
        freq[_dict.syllable(e, 0)] += _dict.weights[e];
    HashMap<String, ArrayList<Integer>> exact =
      new HashMap<String, ArrayList<Integer>>();
    HashMap<String, ArrayList<Integer>> longer =
      new HashMap<String, ArrayList<Integer>>();
    for (int id = 0; id < ns; id++)
    {
      String syl = _dict.syllables[id];
      StringBuilder d = new StringBuilder();
      for (int i = 0; i < syl.length(); i++)
        d.append(t9_digit_of(syl.charAt(i)));
      String ds = d.toString();
      add_to(exact, ds, id);
      for (int k = 1; k < ds.length(); k++)
        add_to(longer, ds.substring(0, k), id);
    }
    for (Map.Entry<String, ArrayList<Integer>> e : exact.entrySet())
    {
      _t9_exact.put(e.getKey(), to_ranges(e.getValue()));
      ArrayList<Integer> ids = new ArrayList<Integer>(e.getValue());
      Collections.sort(ids, new Comparator<Integer>() {
        public int compare(Integer a, Integer b)
        {
          return Double.compare(freq[b], freq[a]);
        }
      });
      int[] r = new int[ids.size()];
      for (int i = 0; i < r.length; i++)
        r[i] = ids.get(i);
      _t9_by_freq.put(e.getKey(), r);
    }
    for (Map.Entry<String, ArrayList<Integer>> e : longer.entrySet())
      _t9_longer.put(e.getKey(), to_ranges(e.getValue()));
  }

  static void add_to(HashMap<String, ArrayList<Integer>> m, String k, int id)
  {
    ArrayList<Integer> l = m.get(k);
    if (l == null)
    {
      l = new ArrayList<Integer>();
      m.put(k, l);
    }
    l.add(id);
  }

  /** [ids] is sorted. */
  static int[] to_ranges(List<Integer> ids)
  {
    ArrayList<Integer> r = new ArrayList<Integer>();
    for (int id : ids)
    {
      int n = r.size();
      if (n > 0 && r.get(n - 1) == id - 1)
        r.set(n - 1, id);
      else
      {
        r.add(id);
        r.add(id);
      }
    }
    int[] a = new int[r.size()];
    for (int i = 0; i < a.length; i++)
      a[i] = r.get(i);
    return a;
  }

  /** Pinyin spellings that the user can choose for the first digits of
      [input], most likely first: complete syllables, longest first, then
      the letters of the first digit. Empty if [input] contains no digits. */
  public List<String> t9_spellings(String input, String reading)
  {
    ArrayList<String> out = new ArrayList<String>();
    String preferred = preferred_spelling(input, reading);
    if (preferred != null)
      out.add(preferred);
    int p = t9_spellings_start(input);
    if (p < 0)
      return out;
    int end = p;
    while (end < input.length() && is_t9_digit(input.charAt(end)))
      end++;
    for (int len = Math.min(_dict.max_syllable_len, end - p); len >= 1; len--)
    {
      int[] ids = _t9_by_freq.get(input.substring(p, p + len));
      if (ids != null)
        for (int id : ids)
          if (!out.contains(_dict.syllables[id]))
            out.add(_dict.syllables[id]);
    }
    String letters = T9_LETTERS[input.charAt(p) - '0'];
    for (int i = 0; i < letters.length(); i++)
    {
      String l = letters.substring(i, i + 1);
      if (!out.contains(l))
        out.add(l);
    }
    return out;
  }

  /** The syllable used by [reading] for the first digits of [input], if it
      is a complete syllable. */
  String preferred_spelling(String input, String reading)
  {
    int p = t9_spellings_start(input);
    if (p < 0 || reading == null)
      return null;
    // Digits and letters are read one for one, apostrophes are not.
    int idx = 0;
    for (int i = 0; i < p; i++)
      if (input.charAt(i) != '\'')
        idx++;
    int at = 0;
    for (String seg : reading.split("'"))
    {
      if (at == idx)
      {
        int end = p;
        while (end < input.length() && is_t9_digit(input.charAt(end)))
          end++;
        if (seg.length() > end - p)
          return null;
        int[] ids = _t9_exact.get(input.substring(p, p + seg.length()));
        return (ids != null && _dict.syllable_id(seg) >= 0) ? seg : null;
      }
      at += seg.length();
      if (at > idx)
        return null;
    }
    return null;
  }

  /** Position of the first digit of [input] or [-1]. */
  public static int t9_spellings_start(String input)
  {
    for (int i = 0; i < input.length(); i++)
      if (is_t9_digit(input.charAt(i)))
        return i;
    return -1;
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
    return (c >= 'a' && c <= 'z') || c == '\'' || is_t9_digit(c);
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
    int[] best_entry = new int[n + 1];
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
        best_entry[i + 1] = -1;
        continue;
      }
      // Fallback for characters that can't be converted.
      if (relax(best_score, best_from, best_text, i, i + 1,
          best_score[i] - UNCONVERTED_COST, input.substring(i, i + 1)))
        best_entry[i + 1] = -1;
      ArrayList<Edge> edges = new ArrayList<Edge>();
      lookup(tokens, i, i, 0, 0, _dict.count, 0., i == 0, edges);
      if (i == 0)
        words_at_start = edges;
      for (Edge e : edges)
      {
        double s = sentence_score(e);
        if (relax(best_score, best_from, best_text, i, e.end,
              best_score[i] + s, _dict.words[e.entry]))
          best_entry[e.end] = e.entry;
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
    if (has_t9(input) && !result.isEmpty())
    {
      Candidate first = result.get(0);
      if (first.entry >= 0)
        first.reading = reading(tokens, input, 0, n, first.entry, 0);
      else
        first.reading = sentence_reading(tokens, input, best_from, best_entry);
      if (first.reading == null)
        first.reading = input;
    }
    return result;
  }

  /** The spelling of the best sentence. */
  String sentence_reading(Token[][] tokens, String input, int[] from,
      int[] entry)
  {
    String r = "";
    for (int j = input.length(); j > 0; j = from[j])
    {
      int i = from[j];
      String part = null;
      if (entry[j] >= 0)
        part = reading(tokens, input, i, j, entry[j], 0);
      if (part == null)
        part = input.substring(i, j);
      if (part.equals("'"))
        continue;
      r = r.isEmpty() ? part : part + "'" + r;
    }
    return r;
  }

  /** The spelling of [input[pos..end)] read as the syllables of [entry] from
      [depth]. Letters typed by the user are kept, digits are replaced by the
      letters of the matching syllable. [null] if it doesn't match. */
  String reading(Token[][] tokens, String input, int pos, int end,
      int entry, int depth)
  {
    if (depth == _dict.length(entry))
      return (pos == end) ? "" : null;
    while (pos < end && tokens[pos] == null)
      pos++;
    if (pos >= end)
      return null;
    int id = _dict.syllable(entry, depth);
    for (Token t : tokens[pos])
    {
      if (id < t.lo || id > t.hi || t.end > end)
        continue;
      String rest = reading(tokens, input, t.end, end, entry, depth + 1);
      if (rest == null)
        continue;
      String part;
      if (is_t9_digit(input.charAt(pos)))
      {
        String syl = _dict.syllables[id];
        part = syl.substring(0, Math.min(syl.length(), t.end - pos));
      }
      else
        part = input.substring(pos, t.end);
      return rest.isEmpty() ? part : part + "'" + rest;
    }
    return null;
  }

  static boolean better(Candidate a, Candidate b)
  {
    if (a.consumed != b.consumed)
      return a.consumed > b.consumed;
    return a.score >= b.score;
  }

  static boolean relax(double[] score, int[] from, String[] text, int i,
      int j, double s, String t)
  {
    if (s > score[j])
    {
      score[j] = s;
      from[j] = i;
      text[j] = t;
      return true;
    }
    return false;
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
    if (is_t9_digit(c))
      return t9_tokens_at(input, pos);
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

  /** Tokens for digits typed on the 9-key layout. */
  Token[] t9_tokens_at(String input, int pos)
  {
    int seg_end = pos;
    while (seg_end < input.length() && is_t9_digit(input.charAt(seg_end)))
      seg_end++;
    ArrayList<Token> ts = new ArrayList<Token>();
    int max_len = Math.min(_dict.max_syllable_len, seg_end - pos);
    for (int len = 1; len <= max_len; len++)
      add_ranges(ts, _t9_exact.get(input.substring(pos, pos + len)),
          pos + len, 0.);
    // Incomplete syllable at the end of the digits.
    if (seg_end - pos <= _dict.max_syllable_len)
      add_ranges(ts, _t9_longer.get(input.substring(pos, seg_end)), seg_end,
          ABBREV_COST);
    // Abbreviation: a single digit for the syllables starting with one of its
    // letters.
    if (seg_end - pos > 1)
      add_ranges(ts, _t9_longer.get(input.substring(pos, pos + 1)), pos + 1,
          ABBREV_COST);
    return ts.toArray(NO_TOKENS);
  }

  static void add_ranges(ArrayList<Token> ts, int[] ranges, int end,
      double cost)
  {
    if (ranges == null)
      return;
    for (int i = 0; i < ranges.length; i += 2)
      ts.add(new Token(ranges[i], ranges[i + 1], end, cost));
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
