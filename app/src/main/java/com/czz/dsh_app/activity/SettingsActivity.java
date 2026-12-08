package com.czz.dsh_app.activity;

import android.content.Intent;
import android.text.Editable;
import android.text.TextUtils;
import android.text.TextWatcher;
import android.view.View;
import android.widget.EditText;
import android.widget.Toast;

import androidx.activity.result.ActivityResultLauncher;
import androidx.activity.result.contract.ActivityResultContracts;

import com.czz.dsh_app.R;
import com.czz.dsh_app.config.ApiKeyStore;
import com.czz.dsh_app.config.BHostStore;
import com.czz.dsh_app.databinding.ActivitySettingsBinding;
import com.czz.dsh_app.net.QrLogin;
import com.google.android.material.dialog.MaterialAlertDialogBuilder;
import com.king.camera.scan.CameraScan;

/**
 * 配置页：顶部状态卡 + B(A 备用)。字段默认只读，点「扫码登录」或「手动输入」才允许编辑。
 * 连接成功/切换模式后 setResult(RESULT_OK)；B 已登录但未选会话时额外带 EXTRA_NEED_SESSION。
 */
public final class SettingsActivity extends BaseActivity<ActivitySettingsBinding> {

    public static final String EXTRA_NEED_SESSION = "extra_need_session";

    private ApiKeyStore apiKeyStore;
    private BHostStore hostStore;
    private String pendingSessionId;
    private String pendingSessionTitle;
    private String pendingCookie = "";
    private String scannedHost = "";
    private ActivityResultLauncher<Intent> scanLauncher;

    @Override
    protected ActivitySettingsBinding inflateBinding() {
        return ActivitySettingsBinding.inflate(getLayoutInflater());
    }

    @Override
    protected void initView() {
        applySystemBarInsets(binding.settingsRoot);
        binding.toolbarSettings.setNavigationOnClickListener(v -> finish());
    }

    @Override
    protected void initData() {
        apiKeyStore = new ApiKeyStore(this);
        hostStore = new BHostStore(this);
        pendingSessionId = hostStore.getSessionId();
        pendingSessionTitle = hostStore.getSessionTitle();

        scanLauncher = registerForActivityResult(
                new ActivityResultContracts.StartActivityForResult(),
                result -> {
                    if (result.getResultCode() != RESULT_OK || result.getData() == null) {
                        return;
                    }
                    String text = CameraScan.parseScanResult(result.getData());
                    if (!TextUtils.isEmpty(text)) {
                        exchangeTicket(text);
                    }
                });

        binding.etHost.setText(hostStore.getHost());
        binding.etHost.setEnabled(false);
        scannedHost = text(binding.etHost);

        pendingCookie = hostStore.getCookie();
        boolean cookieMode = !TextUtils.isEmpty(pendingCookie);
        binding.etToken.setText(hostStore.getToken());
        binding.etToken.setEnabled(false);
        binding.tilToken.setVisibility(cookieMode ? View.GONE : View.VISIBLE);
        binding.tvCredential.setVisibility(cookieMode ? View.VISIBLE : View.GONE);
        binding.tvCredential.setText(R.string.b_credential_scan);

        binding.etApiKey.setText(apiKeyStore.getApiKey());
        binding.etApiKey.setEnabled(false);
        binding.tvAStatus.setText(apiKeyStore.hasApiKey()
                ? R.string.api_key_is_set
                : R.string.api_key_not_set);

        renderStatus();
    }

    @Override
    protected void initListener() {
        binding.btnScanLogin.setOnClickListener(v ->
                scanLauncher.launch(new Intent(this, ScanActivity.class)));
        binding.btnManualLogin.setOnClickListener(v -> enterManualMode());
        binding.btnBEnable.setOnClickListener(v -> enableB());
        binding.btnAManual.setOnClickListener(v -> {
            binding.etApiKey.setEnabled(true);
            binding.etApiKey.requestFocus();
        });
        binding.btnAEnable.setOnClickListener(v -> enableA());
        binding.btnClearAll.setOnClickListener(v -> confirmClearAll());
        binding.etHost.addTextChangedListener(new TextWatcher() {
            @Override
            public void beforeTextChanged(CharSequence s, int start, int count, int after) {
            }

            @Override
            public void onTextChanged(CharSequence s, int start, int before, int count) {
            }

            @Override
            public void afterTextChanged(Editable s) {
                if (!TextUtils.isEmpty(pendingCookie)
                        && !TextUtils.equals(s.toString().trim(), scannedHost)) {
                    // Host 被改过，扫码 Cookie 与 authority 不再匹配，退回手填 token。
                    pendingCookie = "";
                    binding.tilToken.setVisibility(View.VISIBLE);
                    binding.tvCredential.setVisibility(View.GONE);
                    binding.etToken.setEnabled(true);
                    renderStatus();
                }
            }
        });
    }

    private void enterManualMode() {
        pendingCookie = "";
        hideBError();
        binding.tilToken.setVisibility(View.VISIBLE);
        binding.tvCredential.setVisibility(View.GONE);
        binding.etHost.setEnabled(true);
        binding.etToken.setEnabled(true);
        binding.etToken.requestFocus();
        renderStatus();
    }

    private void exchangeTicket(String qrText) {
        showBError(getString(R.string.b_scan_exchanging));
        new Thread(() -> {
            try {
                QrLogin.Ticket ticket = QrLogin.exchange(qrText);
                runOnUiThread(() -> onScanned(ticket));
            } catch (Exception error) {
                runOnUiThread(() -> showBError(getString(R.string.b_scan_failed,
                        error.getMessage())));
            }
        }, "dsh-qr-login").start();
    }

    private void onScanned(QrLogin.Ticket ticket) {
        if (isFinishing() || isDestroyed()) {
            return;
        }
        pendingSessionId = "";
        pendingSessionTitle = "";
        binding.etHost.setText(ticket.origin + "/");
        binding.etHost.setEnabled(false);
        scannedHost = text(binding.etHost);
        // 顺序要紧：先 setText 再写 pendingCookie，否则 etHost 的 TextWatcher
        // 会把刚兑换到的 Cookie 当成“Host 被改过”清掉。
        pendingCookie = ticket.cookie;
        binding.etToken.setText("");
        binding.tilToken.setVisibility(View.GONE);
        binding.tvCredential.setVisibility(View.VISIBLE);
        binding.tvCredential.setText(R.string.b_credential_scan);
        hideBError();
        Toast.makeText(this, R.string.b_scan_success, Toast.LENGTH_SHORT).show();
        renderStatus();
    }

    private void enableB() {
        hideBError();
        String host = text(binding.etHost);
        String token = text(binding.etToken);
        boolean cookieMode = !TextUtils.isEmpty(pendingCookie);
        if (!cookieMode && TextUtils.isEmpty(token)) {
            showBError(getString(R.string.b_need_credential));
            return;
        }
        String sessionId = pendingSessionId;
        String sessionTitle = pendingSessionTitle;
        Runnable apply = () -> {
            if (cookieMode) {
                hostStore.saveCookie(host, pendingCookie, sessionId, sessionTitle);
            } else {
                hostStore.save(host, token, sessionId, sessionTitle);
            }
            returnResult(TextUtils.isEmpty(sessionId));
        };
        boolean wasA = !hostStore.isEnabled() && apiKeyStore.hasApiKey();
        if (wasA) {
            confirmSwitch(R.string.b_switch_b_title, R.string.b_switch_b_msg, apply);
        } else {
            apply.run();
        }
    }

    private void enableA() {
        hideAError();
        String apiKey = text(binding.etApiKey);
        if (TextUtils.isEmpty(apiKey)) {
            showAError(getString(R.string.b_need_api_key));
            return;
        }
        Runnable apply = () -> {
            apiKeyStore.saveApiKey(apiKey);
            hostStore.setMode(false);
            setResult(RESULT_OK);
            finish();
        };
        if (hostStore.isEnabled()) {
            confirmSwitch(R.string.b_switch_a_title, R.string.b_switch_a_msg, apply);
        } else {
            apply.run();
        }
    }

    private void confirmSwitch(int titleRes, int messageRes, Runnable onConfirm) {
        new MaterialAlertDialogBuilder(this)
                .setTitle(titleRes)
                .setMessage(messageRes)
                .setNegativeButton(R.string.b_cancel, null)
                .setPositiveButton(R.string.b_switch_ok, (dialog, which) -> onConfirm.run())
                .show();
    }

    private void confirmClearAll() {
        new MaterialAlertDialogBuilder(this)
                .setTitle(R.string.b_clear_confirm_title)
                .setMessage(R.string.b_clear_confirm_msg)
                .setNegativeButton(R.string.b_cancel, null)
                .setPositiveButton(R.string.b_clear_confirm_ok, (dialog, which) -> {
                    apiKeyStore.clear();
                    hostStore.clear();
                    setResult(RESULT_OK);
                    finish();
                })
                .show();
    }

    private void returnResult(boolean needSession) {
        Intent data = new Intent();
        data.putExtra(EXTRA_NEED_SESSION, needSession);
        setResult(RESULT_OK, data);
        finish();
    }

    private void renderStatus() {
        String host = hostStore.getHost();
        boolean bEnabled = hostStore.isEnabled();
        boolean bReady = hostStore.isReady();
        boolean bCreds = hostStore.hasCredentials();
        boolean aReady = apiKeyStore.hasApiKey();

        if (bEnabled && bReady) {
            String session = TextUtils.isEmpty(hostStore.getSessionTitle())
                    ? hostStore.getSessionId()
                    : hostStore.getSessionTitle();
            String credential = TextUtils.isEmpty(hostStore.getCookie())
                    ? getString(R.string.b_credential_token)
                    : getString(R.string.b_credential_scan);
            binding.tvStatusTitle.setText(R.string.status_b_connected);
            binding.tvStatusDetail.setText(getString(R.string.status_detail_b,
                    host, session, credential));
        } else if (bEnabled && bCreds) {
            binding.tvStatusTitle.setText(R.string.status_need_session);
            binding.tvStatusDetail.setText(host);
        } else if (!bEnabled && aReady) {
            binding.tvStatusTitle.setText(R.string.status_a_connected);
            binding.tvStatusDetail.setText(R.string.status_detail_a);
        } else {
            binding.tvStatusTitle.setText(R.string.status_not_configured);
            binding.tvStatusDetail.setText("");
        }
        binding.tvAStatus.setText(apiKeyStore.hasApiKey()
                ? R.string.api_key_is_set
                : R.string.api_key_not_set);
    }

    private void showBError(String message) {
        binding.tvBError.setText(message);
        binding.tvBError.setVisibility(View.VISIBLE);
    }

    private void hideBError() {
        binding.tvBError.setVisibility(View.GONE);
    }

    private void showAError(String message) {
        binding.tvAError.setText(message);
        binding.tvAError.setVisibility(View.VISIBLE);
    }

    private void hideAError() {
        binding.tvAError.setVisibility(View.GONE);
    }

    private static String text(EditText input) {
        return input.getText() == null ? "" : input.getText().toString().trim();
    }
}
