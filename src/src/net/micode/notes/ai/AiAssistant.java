package net.micode.notes.ai;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Context;
import android.content.DialogInterface;
import android.content.Intent;
import android.util.Log;
import android.widget.ProgressBar;
import android.widget.Toast;

import net.micode.notes.R;
import net.micode.notes.ui.AiSettingsActivity;

/**
 * AI 助手的界面控制器：弹出动作列表，完成发送前检查、后台请求、结果预览与写回。
 * <p>除后台请求本身外，所有方法都在主线程调用。同一时刻只保留一个对话框和一个有效请求。</p>
 */
public class AiAssistant {
    /** 编辑页提供给助手的正文读写入口 */
    public interface NoteBody {
        /**
         * @return 编辑框中的当前正文
         */
        String getText();

        /**
         * 用新内容替换正文，实现方需保证之后能按正常流程保存。
         * @param text 新正文
         */
        void setText(String text);

        /**
         * @return 是否处于清单模式
         */
        boolean isCheckListMode();
    }

    private static final String TAG = "AiAssistant";

    private final Activity mActivity;
    private final NoteBody mNoteBody;

    /** 当前显示的对话框 */
    private AlertDialog mDialog;
    /** 请求序号；取消或离开当前便签时递增，使迟到的结果失效 */
    private int mRequestSerial;

    /**
     * @param activity 承载对话框的页面（构造时不会访问它，可在字段初始化处创建）
     * @param noteBody 正文读写入口
     */
    public AiAssistant(Activity activity, NoteBody noteBody) {
        mActivity = activity;
        mNoteBody = noteBody;
    }

    /**
     * 弹出动作列表（各 AI 动作加「AI 设置」）；清单模式下只提示先退出。
     */
    public void showActionMenu() {
        if (mNoteBody.isCheckListMode()) {
            toast(mActivity.getString(R.string.ai_error_list_mode));
            return;
        }
        final AiAction[] actions = AiAction.values();
        CharSequence[] items = new CharSequence[actions.length + 1];
        for (int i = 0; i < actions.length; i++) {
            items[i] = mActivity.getString(actions[i].getMenuTextId());
        }
        // 最后一项固定是设置入口
        items[actions.length] = mActivity.getString(R.string.ai_settings_title);
        show(new AlertDialog.Builder(mActivity)
                .setTitle(R.string.menu_ai_assistant)
                .setItems(items, new DialogInterface.OnClickListener() {
                    @Override
                    public void onClick(DialogInterface dialog, int which) {
                        if (which < actions.length) {
                            prepare(actions[which]);
                        } else {
                            openSettings();
                        }
                    }
                }));
    }

    /**
     * 作废进行中的请求并关闭对话框。页面销毁或换成另一条便签时必须调用，
     * 否则结果可能写进别的便签。
     */
    public void dismiss() {
        mRequestSerial++;
        if (mDialog != null) {
            mDialog.dismiss();
            mDialog = null;
        }
    }

    /**
     * 发送前检查：正文非空、已配置、已同意外发，全部满足才发起请求。
     * @param action 用户选择的动作
     */
    private void prepare(final AiAction action) {
        final String body = mNoteBody.getText();
        if (body.trim().isEmpty()) {
            toast(mActivity.getString(R.string.ai_error_empty_note));
            return;
        }
        final AiConfig config = new AiConfig(mActivity);
        if (!config.isConfigured()) {
            askToConfigure();
        } else if (!config.isConsentGiven()) {
            askForConsent(config, action, body);
        } else {
            startRequest(config, action, body);
        }
    }

    /**
     * 未配置时引导用户去设置页。
     */
    private void askToConfigure() {
        show(new AlertDialog.Builder(mActivity)
                .setMessage(R.string.ai_not_configured)
                .setNegativeButton(android.R.string.cancel, null)
                .setPositiveButton(R.string.ai_go_settings, new DialogInterface.OnClickListener() {
                    @Override
                    public void onClick(DialogInterface dialog, int which) {
                        openSettings();
                    }
                }));
    }

    /**
     * 首次使用时征得同意：便签是私人内容，外发前必须让用户知情。
     * @param config 当前配置
     * @param action 动作
     * @param body 正文
     */
    private void askForConsent(final AiConfig config, final AiAction action, final String body) {
        show(new AlertDialog.Builder(mActivity)
                .setTitle(R.string.ai_consent_title)
                .setMessage(R.string.ai_consent_message)
                .setNegativeButton(android.R.string.cancel, null)
                .setPositiveButton(R.string.ai_consent_agree,
                        new DialogInterface.OnClickListener() {
                            @Override
                            public void onClick(DialogInterface dialog, int which) {
                                config.setConsentGiven();
                                startRequest(config, action, body);
                            }
                        }));
    }

    /**
     * 显示可取消的进度框，并在后台线程发起请求。
     * @param config 当前配置
     * @param action 动作
     * @param body 完整正文
     */
    private void startRequest(AiConfig config, final AiAction action, String body) {
        int length = AiTextMerger.inputLength(body);
        if (length < body.length()) {
            toast(mActivity.getResources().getQuantityString(
                    R.plurals.ai_truncated, length, length));
        }
        final String input = body.substring(0, length);
        final AiClient client = new AiClient(AiConfig.buildEndpoint(config.getBaseUrl()),
                config.getApiKey(), config.getModel());
        showProgress();
        final int serial = ++mRequestSerial;
        new Thread(new Runnable() {
            @Override
            public void run() {
                request(client, action, input, serial);
            }
        }).start();
    }

    /**
     * 显示等待中的进度框；用户取消后迟到的结果会被丢弃。
     */
    private void showProgress() {
        show(new AlertDialog.Builder(mActivity)
                .setMessage(R.string.ai_loading)
                .setView(new ProgressBar(mActivity))
                .setNegativeButton(android.R.string.cancel, new DialogInterface.OnClickListener() {
                    @Override
                    public void onClick(DialogInterface dialog, int which) {
                        mRequestSerial++;
                    }
                })
                .setOnCancelListener(new DialogInterface.OnCancelListener() {
                    @Override
                    public void onCancel(DialogInterface dialog) {
                        mRequestSerial++;
                    }
                }));
        keepOnOutsideTouch();
    }

    /**
     * 让当前对话框只能通过按钮或返回键关闭，防止误触外部丢掉请求或结果。
     */
    private void keepOnOutsideTouch() {
        if (mDialog != null) {
            mDialog.setCanceledOnTouchOutside(false);
        }
    }

    /**
     * 后台线程：执行请求，再切回主线程处理结果。
     * @param client 请求客户端
     * @param action 动作
     * @param input 发送的正文
     * @param serial 本次请求序号
     */
    private void request(AiClient client, final AiAction action, String input, final int serial) {
        try {
            final String reply = client.chat(action.getSystemPrompt(), input);
            mActivity.runOnUiThread(new Runnable() {
                @Override
                public void run() {
                    if (isCurrent(serial)) {
                        showResult(action, reply);
                    }
                }
            });
        } catch (final AiException e) {
            Log.e(TAG, "AI request failed: " + e.getReason(), e);
            mActivity.runOnUiThread(new Runnable() {
                @Override
                public void run() {
                    if (isCurrent(serial)) {
                        showError(e);
                    }
                }
            });
        }
    }

    /**
     * @param serial 请求序号
     * @return 该请求仍然有效且页面还可以弹窗时为 true
     */
    private boolean isCurrent(int serial) {
        return serial == mRequestSerial && !isActivityGone();
    }

    /**
     * 预览结果，由用户决定应用、复制还是放弃。
     * @param action 动作
     * @param reply 模型回复
     */
    private void showResult(final AiAction action, final String reply) {
        show(new AlertDialog.Builder(mActivity)
                .setTitle(R.string.ai_result_title)
                .setMessage(reply)
                .setNegativeButton(android.R.string.cancel, null)
                .setNeutralButton(R.string.ai_copy, new DialogInterface.OnClickListener() {
                    @Override
                    public void onClick(DialogInterface dialog, int which) {
                        copy(reply);
                    }
                })
                .setPositiveButton(action.getApplyTextId(), new DialogInterface.OnClickListener() {
                    @Override
                    public void onClick(DialogInterface dialog, int which) {
                        apply(action, reply);
                    }
                }));
        keepOnOutsideTouch();
    }

    /**
     * 把结果合并进正文。
     * @param action 动作
     * @param reply 模型回复
     */
    private void apply(AiAction action, String reply) {
        if (!isActivityGone()) {
            mNoteBody.setText(AiTextMerger.merge(action, mNoteBody.getText(), reply));
        }
    }

    /**
     * @param text 要复制到剪贴板的文本
     */
    private void copy(String text) {
        ClipboardManager clipboard =
                (ClipboardManager) mActivity.getSystemService(Context.CLIPBOARD_SERVICE);
        clipboard.setPrimaryClip(ClipData.newPlainText(
                mActivity.getString(R.string.ai_result_title), text));
        toast(mActivity.getString(R.string.ai_copied));
    }

    /**
     * 用对话框展示失败原因（服务端说明可能较长，Toast 显示不全）。
     * @param e 失败异常
     */
    private void showError(AiException e) {
        show(new AlertDialog.Builder(mActivity)
                .setMessage(describe(e))
                .setPositiveButton(android.R.string.ok, null));
    }

    /**
     * @param e 失败异常
     * @return 本地化的错误说明
     */
    private String describe(AiException e) {
        switch (e.getReason()) {
            case HTTP:
                return mActivity.getString(R.string.ai_error_http, e.getStatusCode(),
                        e.getMessage());
            case BAD_RESPONSE:
                return mActivity.getString(R.string.ai_error_bad_response);
            case INVALID_KEY:
                return mActivity.getString(R.string.ai_error_invalid_key);
            case NETWORK:
            default:
                return mActivity.getString(R.string.ai_error_network);
        }
    }

    /**
     * 打开 AI 设置页。
     */
    private void openSettings() {
        mActivity.startActivity(new Intent(mActivity, AiSettingsActivity.class));
    }

    /**
     * 关掉上一个对话框后显示新的；页面已结束时什么也不做。
     * @param builder 待显示对话框的构造器
     */
    private void show(AlertDialog.Builder builder) {
        if (isActivityGone()) {
            return;
        }
        if (mDialog != null) {
            mDialog.dismiss();
        }
        mDialog = builder.show();
    }

    /**
     * @return 页面正在结束或已销毁时为 true
     */
    private boolean isActivityGone() {
        return mActivity.isFinishing() || mActivity.isDestroyed();
    }

    /**
     * @param text 提示文字
     */
    private void toast(String text) {
        Toast.makeText(mActivity, text, Toast.LENGTH_SHORT).show();
    }
}
