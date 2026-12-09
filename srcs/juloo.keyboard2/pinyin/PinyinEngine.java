package juloo.keyboard2.pinyin;

import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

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
  /** Longest word considered, in syllables. */
  static final int MAX_WORD_SYLLABLES = 8;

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
    _learned.put(c.text, (n == null) ? 1 : n + 1);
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
      s += LEARN_WEIGHT * Math.log(1. + learned);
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
