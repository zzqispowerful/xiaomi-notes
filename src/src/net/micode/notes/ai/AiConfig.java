package net.micode.notes.ai;

import android.content.Context;
import android.content.SharedPreferences;

import java.net.URI;
import java.net.URISyntaxException;

/**
 * AI 助手的配置：接口地址、API Key、模型名，以及用户是否同意过外发提示，
 * 保存在应用私有的 SharedPreferences 中（清单里已关闭 allowBackup，不随系统备份导出）。
 * <p>地址校验、端点拼接等是不依赖 Android 的静态方法，便于单元测试。</p>
 */
public class AiConfig {
    /** 默认接口地址 */
    public static final String DEFAULT_BASE_URL = "https://api.deepseek.com";
    /** 默认模型名 */
    public static final String DEFAULT_MODEL = "deepseek-flash";

    private static final String PREFERENCE_NAME = "ai_preferences";
    private static final String KEY_BASE_URL = "base_url";
    private static final String KEY_API_KEY = "api_key";
    private static final String KEY_MODEL = "model";
    private static final String KEY_CONSENT = "consent_given";

    private static final String ENDPOINT_PATH = "/chat/completions";
    private static final int MAX_PORT = 65535;

    private final SharedPreferences mPrefs;

    /**
     * @param context 用于打开 SharedPreferences 的上下文
     */
    public AiConfig(Context context) {
        mPrefs = context.getSharedPreferences(PREFERENCE_NAME, Context.MODE_PRIVATE);
    }

    /**
     * @return 接口地址
     */
    public String getBaseUrl() {
        return mPrefs.getString(KEY_BASE_URL, DEFAULT_BASE_URL);
    }

    /**
     * @return API Key，未填写时为空串
     */
    public String getApiKey() {
        return mPrefs.getString(KEY_API_KEY, "");
    }

    /**
     * @return 模型名
     */
    public String getModel() {
        return mPrefs.getString(KEY_MODEL, DEFAULT_MODEL);
    }

    /**
     * 保存三项设置；首尾空白（常见于粘贴）会被去掉，模型名留空时回落到默认值。
     * @param baseUrl 接口地址，调用方应先用 {@link #isValidBaseUrl(String)} 校验
     * @param apiKey API Key
     * @param model 模型名
     */
    public void save(String baseUrl, String apiKey, String model) {
        String trimmedModel = model.trim();
        mPrefs.edit()
                .putString(KEY_BASE_URL, baseUrl.trim())
                .putString(KEY_API_KEY, apiKey.trim())
                .putString(KEY_MODEL, trimmedModel.isEmpty() ? DEFAULT_MODEL : trimmedModel)
                .apply();
    }

    /**
     * @return 当前配置是否足以发起请求
     */
    public boolean isConfigured() {
        return isConfigured(getBaseUrl(), getApiKey(), getModel());
    }

    /**
     * @return 用户是否已同意把便签内容发送给第三方服务
     */
    public boolean isConsentGiven() {
        return mPrefs.getBoolean(KEY_CONSENT, false);
    }

    /**
     * 记住用户已经同意外发提示。
     */
    public void setConsentGiven() {
        mPrefs.edit().putBoolean(KEY_CONSENT, true).apply();
    }

    /**
     * @param baseUrl 接口地址
     * @param apiKey API Key
     * @param model 模型名
     * @return 地址合法且 Key、模型名都非空时为 true
     */
    public static boolean isConfigured(String baseUrl, String apiKey, String model) {
        return isValidBaseUrl(baseUrl) && !isBlank(apiKey) && !isBlank(model);
    }

    /**
     * 接口地址必须是带主机名的 https 地址，且不带查询串和片段（否则无法在后面拼路径）。
     * @param baseUrl 待校验的地址，可为 null
     * @return 合法返回 true
     */
    public static boolean isValidBaseUrl(String baseUrl) {
        if (baseUrl == null) {
            return false;
        }
        try {
            URI uri = new URI(baseUrl.trim());
            return "https".equalsIgnoreCase(uri.getScheme()) && uri.getHost() != null
                    && uri.getPort() <= MAX_PORT && uri.getQuery() == null
                    && uri.getFragment() == null;
        } catch (URISyntaxException e) {
            // 用户输入不是 URI 属于正常的校验失败，结果通过返回值告知
            return false;
        }
    }

    /**
     * 由接口地址拼出完整端点：去掉尾部的 '/' 后接 /chat/completions。
     * @param baseUrl 接口地址
     * @return 完整端点
     * @throws IllegalArgumentException 地址不是合法的 https 地址
     */
    public static String buildEndpoint(String baseUrl) {
        if (!isValidBaseUrl(baseUrl)) {
            throw new IllegalArgumentException("Base URL must be a valid https URL");
        }
        String url = baseUrl.trim();
        int end = url.length();
        while (end > 0 && url.charAt(end - 1) == '/') {
            end--;
        }
        return url.substring(0, end) + ENDPOINT_PATH;
    }

    /**
     * @param text 任意字符串
     * @return null 或只有空白时为 true
     */
    private static boolean isBlank(String text) {
        return text == null || text.trim().isEmpty();
    }
}
