package net.micode.notes.ui;

import android.app.ActionBar;
import android.app.Activity;
import android.os.Bundle;
import android.view.MenuItem;
import android.view.View;
import android.widget.EditText;
import android.widget.Toast;

import net.micode.notes.R;
import net.micode.notes.ai.AiConfig;

/**
 * AI 助手设置页：填写接口地址、API Key 和模型名。
 * 入口在编辑页的 AI 菜单和应用设置页。
 */
public class AiSettingsActivity extends Activity {
    private EditText mBaseUrlView;
    private EditText mApiKeyView;
    private EditText mModelView;

    /**
     * 加载布局并回填已保存的设置。
     * @param savedInstanceState 保存的实例状态
     */
    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.ai_settings);
        ActionBar actionBar = getActionBar();
        if (actionBar != null) {
            actionBar.setDisplayHomeAsUpEnabled(true);
        }

        mBaseUrlView = (EditText) findViewById(R.id.et_ai_base_url);
        mApiKeyView = (EditText) findViewById(R.id.et_ai_api_key);
        mModelView = (EditText) findViewById(R.id.et_ai_model);

        AiConfig config = new AiConfig(this);
        mBaseUrlView.setText(config.getBaseUrl());
        mApiKeyView.setText(config.getApiKey());
        mModelView.setText(config.getModel());

        findViewById(R.id.btn_ai_save).setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                save();
            }
        });
    }

    /**
     * 左上角返回键直接结束本页，回到打开它的页面（编辑页或设置页）。
     * @param item 被点击的菜单项
     * @return 是否已处理
     */
    @Override
    public boolean onOptionsItemSelected(MenuItem item) {
        if (item.getItemId() == android.R.id.home) {
            finish();
            return true;
        }
        return super.onOptionsItemSelected(item);
    }

    /**
     * 校验并保存；地址不是 https 时拒绝保存，避免 Key 和正文走明文传输。
     */
    private void save() {
        String baseUrl = mBaseUrlView.getText().toString();
        if (!AiConfig.isValidBaseUrl(baseUrl)) {
            Toast.makeText(this, R.string.ai_settings_error_url, Toast.LENGTH_SHORT).show();
            return;
        }
        new AiConfig(this).save(baseUrl, mApiKeyView.getText().toString(),
                mModelView.getText().toString());
        Toast.makeText(this, R.string.ai_settings_saved, Toast.LENGTH_SHORT).show();
        finish();
    }
}
