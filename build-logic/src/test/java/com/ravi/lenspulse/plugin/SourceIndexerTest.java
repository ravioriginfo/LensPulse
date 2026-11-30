package com.ravi.lenspulse.plugin;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import java.util.List;
import java.util.stream.Collectors;
import org.junit.Test;

public class SourceIndexerTest {

    private static final String KT = String.join("\n",
            "package com.app",
            "",
            "class SplashActivity : AppCompatActivity() {",
            "    override fun onCreate(savedInstanceState: Bundle?) {",
            "        super.onCreate(savedInstanceState)",
            "        val s = \"not a } brace\"",
            "        initSdk()",
            "    }",
            "",
            "    private fun initSdk() {",
            "        loadRemoteConfig() // } in comment",
            "    }",
            "",
            "    private fun short() = 42",
            "",
            "    companion object {",
            "        fun create(): Int = 1",
            "    }",
            "}",
            "",
            "object Repo {",
            "    fun add(sku: String): Int {",
            "        return 1",
            "    }",
            "}",
            "",
            "private fun Fragment.page(title: String): View =",
            "    LinearLayout(requireContext())",
            "");

    @Test
    public void indexesKotlinFunctionsByInnermostClass() {
        List<SourceIndexer.Snippet> s = SourceIndexer.index("SplashActivity.kt", KT);
        List<String> keys = s.stream().map(x -> x.key).collect(Collectors.toList());
        assertEquals(List.of("SplashActivity.onCreate", "SplashActivity.initSdk", "SplashActivity.short",
                "Companion.create", "Repo.add", "SplashActivityKt.page"), keys);
        SourceIndexer.Snippet onCreate = s.get(0);
        assertEquals(4, onCreate.line);
        assertEquals("override fun onCreate(savedInstanceState: Bundle?) {", onCreate.lines.get(0));
        assertEquals("}", onCreate.lines.get(onCreate.lines.size() - 1));
        assertEquals(5, onCreate.lines.size());
        assertEquals(1, s.get(2).lines.size()); // expression body
        assertEquals(2, s.get(5).lines.size()); // multi-line expression body
    }

    @Test
    public void indexesJavaMethods() {
        String java = String.join("\n",
                "public class Cart {",
                "    private final List<String> items = new ArrayList<>();",
                "    public int add(String sku) {",
                "        if (sku == null) return 0;",
                "        items.add(sku);",
                "        return items.size();",
                "    }",
                "    static <T> T pick(List<T> l) { return l.get(0); }",
                "}");
        List<SourceIndexer.Snippet> s = SourceIndexer.index("Cart.java", java);
        assertEquals(List.of("Cart.add", "Cart.pick"), s.stream().map(x -> x.key).collect(Collectors.toList()));
        assertEquals(5, s.get(0).lines.size());
    }

    @Test
    public void writesParsableFormat() {
        StringBuilder sb = new StringBuilder();
        SourceIndexer.write(SourceIndexer.index("A.kt", "class A {\n    fun b() {\n        c()\n    }\n}\n"), sb);
        assertTrue(sb.toString().startsWith("@@ A.b\tA.kt\t2\n|fun b() {\n|    c()\n|}\n"));
    }
}
