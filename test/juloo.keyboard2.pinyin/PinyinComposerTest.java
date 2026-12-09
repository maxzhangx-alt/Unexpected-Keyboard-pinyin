package juloo.keyboard2.pinyin;

import android.view.inputmethod.InputConnection;
import java.lang.reflect.InvocationHandler;
import java.lang.reflect.Method;
import java.lang.reflect.Proxy;
import java.util.List;
import org.junit.Before;
import org.junit.Test;
import java.io.FileInputStream;
import java.io.InputStream;
import static org.junit.Assert.*;

/** Drive [PinyinComposer] against a fake editor. Android classes are stubs
    returning default values (see [testOptions] in build.gradle.kts). */
public class PinyinComposerTest
{
  /** A minimal text field: committed text with an optional composing region
      at the cursor, which is always at the end of the text. */
  static final class FakeEditor implements InvocationHandler
  {
    final StringBuilder text = new StringBuilder();
    int composing_start = -1;

    public Object invoke(Object proxy, Method m, Object[] args)
    {
      switch (m.getName())
      {
        case "setComposingText":
          replace_composing(args[0].toString());
          composing_start = text.length() - args[0].toString().length();
          if (args[0].toString().isEmpty())
            composing_start = -1;
          return true;
        case "commitText":
          replace_composing(args[0].toString());
          composing_start = -1;
          return true;
        case "finishComposingText":
          composing_start = -1;
          return true;
        default:
          Class<?> r = m.getReturnType();
          if (r == boolean.class) return true;
          if (r == int.class) return 0;
          return null;
      }
    }

    void replace_composing(String s)
    {
      if (composing_start >= 0)
        text.setLength(composing_start);
      text.append(s);
    }

    String composing()
    {
      return composing_start < 0 ? "" : text.substring(composing_start);
    }
  }

  FakeEditor editor;
  InputConnection ic;
  PinyinComposer composer;
  List<PinyinEngine.Candidate> candidates;
  List<String> spellings;

  @Before
  public void setUp() throws Exception
  {
    editor = new FakeEditor();
    ic = (InputConnection)Proxy.newProxyInstance(
        InputConnection.class.getClassLoader(),
        new Class<?>[]{ InputConnection.class }, editor);
    if (PinyinComposer._engine == null)
      try (InputStream inp = new FileInputStream("assets/pinyin/dict.txt"))
      {
        PinyinComposer._engine = new PinyinEngine(PinyinDict.load(inp));
      }
    // No context and no handler: the dictionary is already loaded.
    composer = new PinyinComposer(null, null,
        new PinyinComposer.Callback() {
          public void pinyin_candidates_changed(List<PinyinEngine.Candidate> c,
              List<String> s)
          {
            candidates = c;
            spellings = s;
          }
        });
  }

  void type(String s)
  {
    for (char c : s.toCharArray())
      assertTrue(composer.typed(c, ic));
  }

  @Test
  public void type_and_commit_with_space()
  {
    type("nihao");
    assertEquals("nihao", editor.composing());
    assertEquals("你好", candidates.get(0).text);
    assertTrue(composer.commit_best(ic));
    assertEquals("你好", editor.text.toString());
    assertEquals("", editor.composing());
    assertTrue(candidates.isEmpty());
    assertFalse(composer.commit_best(ic)); // Space is typed normally now
  }

  @Test
  public void backspace()
  {
    type("nihaom");
    assertTrue(composer.backspace(ic));
    assertEquals("nihao", editor.composing());
    for (int i = 0; i < 5; i++)
      assertTrue(composer.backspace(ic));
    assertEquals("", editor.text.toString());
    assertFalse(composer.is_composing());
    assertFalse(composer.backspace(ic)); // Deletes text normally
  }

  @Test
  public void enter_commits_letters()
  {
    type("hello");
    assertTrue(composer.commit_raw(ic));
    assertEquals("hello", editor.text.toString());
    assertFalse(composer.is_composing());
  }

  @Test
  public void punctuation_commits_first()
  {
    type("women");
    assertFalse(composer.typed('，', ic)); // The caller then sends '，'
    assertEquals("我们", editor.text.toString());
  }

  @Test
  public void select_partial_candidate()
  {
    type("nihaoma");
    int idx = -1;
    for (int i = 0; i < candidates.size(); i++)
      if (candidates.get(i).text.equals("你好") && candidates.get(i).consumed == 5)
        idx = i;
    assertTrue(idx >= 0);
    composer.select(idx, ic);
    assertEquals("你好ma", editor.text.toString());
    assertEquals("ma", editor.composing());
    assertTrue(composer.commit_best(ic));
    assertEquals("你好吗", editor.text.toString());
  }

  @Test
  public void apostrophe()
  {
    assertFalse(composer.typed('\'', ic)); // Not composing: typed normally
    type("xi'an");
    assertEquals("西安", candidates.get(0).text);
  }

  /** Type digits on the 9-key layout. */
  void type_t9(String digits)
  {
    for (char d : digits.toCharArray())
      assertTrue(composer.typed(
            (char)(PinyinEngine.T9_KEY_BASE + (d - '0')), ic));
  }

  @Test
  public void t9_input()
  {
    type_t9("64426");
    assertEquals("ni'hao", editor.composing());
    assertEquals("你好", candidates.get(0).text);
    assertTrue(composer.commit_best(ic));
    assertEquals("你好", editor.text.toString());
    // Digits from the number keys are not converted.
    assertFalse(composer.typed('2', ic));
    // The separator key isn't consumed when not composing.
    assertFalse(composer.typed((char)(PinyinEngine.T9_KEY_BASE + 1), ic));
  }

  @Test
  public void t9_spellings()
  {
    type_t9("9426");
    assertEquals("xiao", editor.composing());
    assertEquals("xiao", spellings.get(0));
    int xi = spellings.indexOf("xi");
    assertTrue(xi > 0);
    composer.select_spelling(xi, ic);
    assertEquals("xi'an", editor.composing());
    assertEquals("西安", candidates.get(0).text);
    assertEquals(PinyinEngine.t9_spellings_start("xi26"), 2);
    // Backspace un-fixes the spelling once nothing follows it.
    composer.backspace(ic);
    composer.backspace(ic);
    assertEquals(1, composer._locked.size());
    composer.backspace(ic);
    assertTrue(composer._locked.isEmpty());
    assertEquals("94", composer._input.toString());
    // Enter commits the pinyin, not the digits.
    assertTrue(composer.commit_raw(ic));
    assertTrue(editor.text.toString().matches("[a-z]+"));
  }

  @Test
  public void delete_slider()
  {
    type("nihaoma");
    assertEquals(7, composer.slider_start());
    composer.slider_set(2, ic);
    assertEquals("nihao", editor.composing());
    composer.slider_set(7, ic); // Everything removed
    assertEquals("", editor.text.toString());
    assertFalse(composer.is_composing());
    composer.slider_set(1, ic); // Slide back
    assertEquals("nihaom", editor.composing());
    composer.slider_end();
    assertTrue(composer.commit_best(ic));
    assertFalse(composer.is_composing());
    assertTrue(editor.text.toString().startsWith("你好"));
  }

  @Test
  public void learn_and_forget()
  {
    type("shi");
    String first = candidates.get(0).text;
    int idx = 1;
    String picked = candidates.get(idx).text;
    composer.select(idx, ic);
    type("shi");
    assertEquals(picked, candidates.get(0).text); // Learned
    boolean[] was_learned = new boolean[1];
    assertEquals(picked, composer.forget(0, was_learned).text);
    assertTrue(was_learned[0]);
    assertEquals(first, candidates.get(0).text); // Back to normal
    composer.forget(0, was_learned); // Not learned: ranked lower
    assertFalse(was_learned[0]);
    assertNotEquals(first, candidates.get(0).text);
    composer.select(candidates.indexOf(find(first)), ic); // Picked again
    type("shi");
    assertEquals(first, candidates.get(0).text);
    PinyinComposer._engine.learned().clear();
  }

  PinyinEngine.Candidate find(String text)
  {
    for (PinyinEngine.Candidate c : candidates)
      if (c.text.equals(text))
        return c;
    return null;
  }

  @Test
  public void cancel()
  {
    type("abc");
    composer.cancel(ic);
    assertEquals("", editor.text.toString());
    assertFalse(composer.is_composing());
  }
}
