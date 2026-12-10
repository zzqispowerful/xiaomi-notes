package net.micode.notes.ai;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

/** {@link AiConfig} 静态校验方法的单元测试。 */
public class AiConfigTest {

    /** 合法的 https 地址（含路径、端口、首尾空白、大写协议）。 */
    @Test
    public void acceptsHttpsUrls() {
        assertTrue(AiConfig.isValidBaseUrl(AiConfig.DEFAULT_BASE_URL));
        assertTrue(AiConfig.isValidBaseUrl("https://example.com:8443/v1/"));
        assertTrue(AiConfig.isValidBaseUrl("  HTTPS://example.com  "));
    }

    /** 明文、缺协议、缺主机、带查询串等都拒绝。 */
    @Test
    public void rejectsOtherUrls() {
        String[] urls = {
            null, "", "   ", "http://example.com", "example.com", "ftp://example.com",
            "https://", "https:///v1", "https://exa mple.com", "https://example.com?a=1",
            "https://example.com#x", "https://example.com:99999"
        };
        for (String url : urls) {
            assertFalse("should reject: " + url, AiConfig.isValidBaseUrl(url));
        }
    }

    /** 端点拼接会去掉尾部斜杠。 */
    @Test
    public void buildEndpointStripsTrailingSlashes() {
        assertEquals("https://api.deepseek.com/chat/completions",
                AiConfig.buildEndpoint("https://api.deepseek.com"));
        assertEquals("https://example.com/v1/chat/completions",
                AiConfig.buildEndpoint(" https://example.com/v1// "));
    }

    /** 非 https 地址无法拼出端点。 */
    @Test(expected = IllegalArgumentException.class)
    public void buildEndpointRejectsHttp() {
        AiConfig.buildEndpoint("http://example.com");
    }

    /** 三项齐全且地址合法才算已配置。 */
    @Test
    public void isConfiguredNeedsAllFields() {
        String url = AiConfig.DEFAULT_BASE_URL;
        assertTrue(AiConfig.isConfigured(url, "key", AiConfig.DEFAULT_MODEL));
        assertFalse(AiConfig.isConfigured(url, "", AiConfig.DEFAULT_MODEL));
        assertFalse(AiConfig.isConfigured(url, "  ", AiConfig.DEFAULT_MODEL));
        assertFalse(AiConfig.isConfigured(url, null, AiConfig.DEFAULT_MODEL));
        assertFalse(AiConfig.isConfigured(url, "key", ""));
        assertFalse(AiConfig.isConfigured("http://example.com", "key", "m"));
    }
}
