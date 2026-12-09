package com.nancheung.plugins.jetbrains.legadoreader.api;

import org.junit.Test;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

/**
 * 地址规范化单元测试
 * 覆盖「无协议 / 带协议 / 带尾斜杠」三种等价写法与实际部署差异
 *
 * @author NanCheung
 */
public class AddressNormalizerTest {

    @Test
    public void addsHttpSchemeWhenMissing() {
        assertEquals("http://127.0.0.1:1122", AddressNormalizer.normalize("127.0.0.1:1122"));
    }

    @Test
    public void keepsExplicitScheme() {
        assertEquals("https://host:7501", AddressNormalizer.normalize("https://host:7501"));
        assertEquals("http://host:1234", AddressNormalizer.normalize("http://host:1234"));
    }

    @Test
    public void stripsTrailingSlash() {
        assertEquals("http://host:1234", AddressNormalizer.normalize("http://host:1234/"));
        assertEquals("http://host:1234", AddressNormalizer.normalize("host:1234///"));
    }

    @Test
    public void trimsWhitespace() {
        assertEquals("http://host:1234", AddressNormalizer.normalize("  host:1234  "));
    }

    @Test
    public void detectsExplicitScheme() {
        assertTrue(AddressNormalizer.hasExplicitScheme("http://host"));
        assertTrue(AddressNormalizer.hasExplicitScheme("HTTPS://host"));
        assertFalse("host:port 中的冒号不是协议前缀", AddressNormalizer.hasExplicitScheme("host:1234"));
        assertFalse(AddressNormalizer.hasExplicitScheme("127.0.0.1:1122"));
        assertFalse(AddressNormalizer.hasExplicitScheme(null));
    }

    @Test
    public void switchesScheme() {
        assertEquals("https://host:1234", AddressNormalizer.toHttps("http://host:1234"));
        assertEquals("http://host:1234", AddressNormalizer.toHttp("https://host:1234"));
        assertEquals("https://host:1234", AddressNormalizer.toHttps("host:1234"));
    }

    @Test
    public void handlesEmptyInput() {
        assertEquals("", AddressNormalizer.normalize(""));
        assertEquals("", AddressNormalizer.normalize("   "));
        assertEquals(null, AddressNormalizer.normalize(null));
    }

    @Test
    public void buildsRequestUrlWithoutDoubleSlash() {
        String base = AddressNormalizer.normalize("http://host:1234/");

        assertEquals("http://host:1234/getBookshelf", base + AddressEnum.GET_BOOKSHELF.getAddress());
    }
}
