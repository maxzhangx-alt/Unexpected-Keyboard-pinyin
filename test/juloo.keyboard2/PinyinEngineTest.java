package juloo.keyboard2;

import java.io.FileInputStream;
import java.io.InputStream;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import juloo.keyboard2.pinyin.PinyinDict;
import juloo.keyboard2.pinyin.PinyinEngine;
import org.junit.BeforeClass;
import org.junit.Test;
import static org.junit.Assert.*;

public class PinyinEngineTest
{
  static PinyinEngine engine;

  @BeforeClass
  public static void load() throws Exception
  {
    try (InputStream inp = new FileInputStream("assets/pinyin/dict.txt"))
    {
      engine = new PinyinEngine(PinyinDict.load(inp));
    }
  }

  static List<PinyinEngine.Candidate> q(String input)
  {
    return engine.query(input, 20);
  }

  static void first(String input, String expected)
  {
    List<PinyinEngine.Candidate> c = q(input);
    assertFalse("No candidates for " + input, c.isEmpty());
    assertEquals(input, expected, c.get(0).text);
    assertEquals(input.length(), c.get(0).consumed);
  }

  static void contains(String input, String expected)
  {
    for (PinyinEngine.Candidate c : q(input))
      if (c.text.equals(expected))
        return;
    fail(expected + " not in candidates for " + input);
  }

  @Test
  public void t9()
  {
    first("64426", "你好");
    first("94664486", "中国");
    first("943943", "这些");
    contains("943943", "谢谢");
    contains("94'26", "西安");
    first("xi26", "西安");
    assertEquals("ni'hao", q("64426").get(0).reading);
    assertNull(q("nihao").get(0).reading);
    assertEquals("zhe", // The spelling of the first candidate, 这
        engine.t9_spellings("943", q("943").get(0).reading).get(0));
    assertTrue(engine.t9_spellings("943", null).contains("zhe"));
  }

  @Test
  public void words()
  {
    first("nihao", "你好");
    first("zhongguo", "中国");
    first("xian", "先");
    first("shurufa", "输入法");
    first("lvse", "绿色");
    first("fangan", "方案");
  }

  @Test
  public void apostrophe()
  {
    first("xi'an", "西安");
  }

  @Test
  public void sentences()
  {
    first("woshizhongguoren", "我是中国人");
    first("jintiantianqihenhao", "今天天气很好");
    first("woxiangqubeijing", "我想去北京");
  }

  @Test
  public void abbreviations()
  {
    contains("zg", "中国");
    contains("nh", "你好");
    first("zhon", "中");
  }

  @Test
  public void partial_candidates()
  {
    // Candidates converting only the beginning of the input.
    List<PinyinEngine.Candidate> c = q("nihaoma");
    boolean found = false;
    for (PinyinEngine.Candidate x : c)
      if (x.text.equals("你好") && x.consumed == 5)
        found = true;
    assertTrue(found);
  }

  @Test
  public void corrections()
  {
    first("zhogn", "中");
    first("zhognguo", "中国");
    contains("xign", "星");
    contains("jv", "句");
    // Swapped letters
    first("xiexei", "谢谢");
    first("nihoa", "你好");
    first("zhognugo", "中国");
  }

  @Test
  public void fuzzy()
  {
    try
    {
      engine.set_options(new HashSet<String>(Arrays.asList("z_zh", "in_ing", "n_l")), true);
      contains("zongguo", "中国");
      contains("xinfu", "幸福");
      contains("niuxing", "流行");
      first("zhongguo", "中国"); // Exact matches still come first
      first("nihao", "你好");
    }
    finally
    {
      engine.set_options(Collections.<String>emptySet(), true);
    }
    // Disabled by default
    for (PinyinEngine.Candidate c : q("zongguo"))
      assertNotEquals("中国", c.text);
  }

  @Test
  public void unconvertible()
  {
    // Every character is converted or kept as is.
    List<PinyinEngine.Candidate> c = q("iii");
    assertFalse(c.isEmpty());
    assertEquals(3, c.get(0).consumed);
  }
}
