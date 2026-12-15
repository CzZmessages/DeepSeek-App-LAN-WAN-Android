package com.czz.dsh_app.activity;

import android.content.Intent;
import android.text.Editable;
import android.text.TextUtils;
import android.text.TextWatcher;
import android.view.View;
import android.widget.EditText;
import android.widget.TextView;
import android.widget.Toast;

import androidx.activity.result.ActivityResultLauncher;
import androidx.activity.result.contract.ActivityResultContracts;

import com.czz.dsh_app.R;
import com.czz.dsh_app.config.ApiKeyStore;
import com.czz.dsh_app.config.BHostStore;
import com.czz.dsh_app.databinding.ActivitySettingsBinding;
import com.czz.dsh_app.model.BHostProfile;
import com.czz.dsh_app.net.QrLogin;
import com.google.android.material.dialog.MaterialAlertDialogBuilder;
import com.king.camera.scan.CameraScan;

import java.util.List;
import java.util.UUID;

/**
 * 配置页：顶部状态卡 + B(A 备用)。字段默认只读，点「扫码登录」或「手动输入」才允许编辑。
 * 连接成功/切换模式后 setResult(RESULT_OK)；B 已登录但未选会话时额外带 EXTRA_NEED_SESSION。
 */
public final class SettingsActivity extends BaseActivity<ActivitySettingsBinding> {

    public static final String EXTRA_NEED_SESSION = "extra_need_session";

    private ApiKeyStore apiKeyStore;
    private BHostStore hostStore;
    private String editingProfileId;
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

        binding.etApiKey.setText(apiKeyStore.getApiKey());
        binding.etApiKey.setEnabled(false);
        binding.tvAStatus.setText(apiKeyStore.hasApiKey()
                ? R.string.api_key_is_set
                : R.string.api_key_not_set);

        showProfileInForm(hostStore.getActiveProfile());
        renderProfileList();
        renderStatus();
    }

    @Override
    protected void initListener() {
        binding.btnProfileNew.setOnClickListener(v -> showProfileInForm(null));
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

    /**
     * 把一套档案填入 B 表单；profile 为 null 表示新建档案。
     * 已有档案默认只读，要改凭证需点“扫码登录”或“手动输入”。
     */
    private void showProfileInForm(BHostProfile profile) {
        hideBError();
        editingProfileId = profile == null ? null : profile.getId();
        pendingSessionId = profile == null ? "" : profile.getSessionId();
        pendingSessionTitle = profile == null ? "" : profile.getSessionTitle();
        binding.etProfileName.setText(profile == null ? "" : profile.getName());

        // 顺序要紧：先 setText 再写 pendingCookie，否则 etHost 的 TextWatcher
        // 会把刚填进来的 Cookie 当成“Host 被改过”清掉。
        binding.etHost.setText(profile == null ? "" : profile.getHost());
        scannedHost = text(binding.etHost);
        pendingCookie = profile == null ? "" : profile.getCookie();
        boolean cookieMode = !pendingCookie.isEmpty();

        binding.etHost.setEnabled(profile == null);
        binding.etToken.setText(profile == null ? "" : profile.getToken());
        binding.etToken.setEnabled(profile == null);
        binding.tilToken.setVisibility(cookieMode ? View.GONE : View.VISIBLE);
        binding.tvCredential.setVisibility(cookieMode ? View.VISIBLE : View.GONE);
        binding.tvCredential.setText(R.string.b_credential_scan);
        if (profile == null) {
            binding.tvEditTarget.setText(R.string.b_profile_new_target);
        } else {
            binding.tvEditTarget.setText(getString(R.string.b_profile_edit_target,
                    profile.displayName()));
        }
        renderStatus();
    }

    /** 重画设置页的档案列表：当前档案排第一，带“当前”标记。 */
    private void renderProfileList() {
        binding.layoutProfiles.removeAllViews();
        List<BHostProfile> profiles = hostStore.listProfiles();
        // A 模式下不标“当前”：当前档案只有在 B 模式启用时才算生效。
        String activeId = hostStore.isEnabled() ? hostStore.getActiveProfileId() : "";
        for (BHostProfile profile : profiles) {
            View row = getLayoutInflater().inflate(R.layout.item_profile,
                    binding.layoutProfiles, false);
            TextView name = row.findViewById(R.id.tv_profile_name);
            TextView host = row.findViewById(R.id.tv_profile_host);
            TextView active = row.findViewById(R.id.tv_profile_active);
            String label = profile.displayName();
            name.setText(label.isEmpty() ? profile.getHost() : label);
            host.setText(profile.getHost());
            active.setVisibility(profile.getId().equals(activeId) ? View.VISIBLE : View.GONE);
            row.setOnClickListener(v -> selectProfile(profile));
            row.findViewById(R.id.btn_profile_edit).setOnClickListener(v ->
                    showProfileInForm(profile));
            row.findViewById(R.id.btn_profile_delete).setOnClickListener(v ->
                    confirmDeleteProfile(profile));
            binding.layoutProfiles.addView(row);
        }
        binding.tvProfilesEmpty.setVisibility(profiles.isEmpty() ? View.VISIBLE : View.GONE);
    }

    /** 点档案行 = 切为当前档案；该档案没有会话时，带回主界面弹出会话列表。 */
    private void selectProfile(BHostProfile profile) {
        if (profile.getId().equals(hostStore.getActiveProfileId()) && hostStore.isEnabled()) {
            return;
        }
        Runnable apply = () -> {
            hostStore.setActiveProfile(profile.getId());
            returnResult(needSessionAfterSwitch());
        };
        if (!hostStore.isEnabled() && apiKeyStore.hasApiKey()) {
            confirmSwitch(R.string.b_switch_b_title, R.string.b_switch_b_msg, apply);
        } else {
            apply.run();
        }
    }

    private void confirmDeleteProfile(BHostProfile profile) {
        new MaterialAlertDialogBuilder(this)
                .setTitle(R.string.b_profile_delete_title)
                .setMessage(getString(R.string.b_profile_delete_msg, profile.displayName()))
                .setNegativeButton(R.string.b_cancel, null)
                .setPositiveButton(R.string.conversation_delete, (dialog, which) ->
                        deleteProfile(profile))
                .show();
    }

    private void deleteProfile(BHostProfile profile) {
        boolean wasActive = profile.getId().equals(hostStore.getActiveProfileId());
        hostStore.deleteProfile(profile.getId());
        if (wasActive) {
            // 删除当前档案后 HostStore 已回退到剩余档案（或停用 B），回主界面按新档案处理。
            returnResult(needSessionAfterSwitch());
            return;
        }
        if (profile.getId().equals(editingProfileId)) {
            showProfileInForm(hostStore.getActiveProfile());
        }
        renderProfileList();
        renderStatus();
    }

    private void enterManualMode() {
        pendingCookie = "";
        hideBError();
        binding.tilToken.setVisibility(View.VISIBLE);
        binding.tvCredential.setVisibility(View.GONE);
        binding.etHost.setEnabled(true);
        binding.etToken.setEnabled(true);
        binding.etToken.requestFocus()  ;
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
        String name = text(binding.etProfileName);
        String token = text(binding.etToken);
        boolean cookieMode = !TextUtils.isEmpty(pendingCookie);
        if (TextUtils.isEmpty(host)) {
            showBError(getString(R.string.b_need_host));
            return;
        }
        if (!cookieMode && TextUtils.isEmpty(token)) {
            showBError(getString(R.string.b_need_credential));
            return;
        }
        String sessionId = pendingSessionId;
        String sessionTitle = pendingSessionTitle;
        Runnable apply = () -> {
            BHostProfile existing = hostStore.getProfile(editingProfileId);
            String id = editingProfileId == null
                    ? UUID.randomUUID().toString()
                    : editingProfileId;
            int sortOrder = existing == null ? 0 : existing.getSortOrder();
            BHostProfile profile = new BHostProfile(id, name, host,
                    cookieMode ? "" : token,
                    cookieMode ? pendingCookie : "",
                    sessionId, sessionTitle, sortOrder, System.currentTimeMillis());
            hostStore.upsertProfile(profile, true);
            returnResult(needSessionAfterSwitch());
        };
        boolean wasA = !hostStore.isEnabled() && apiKeyStore.hasApiKey();
        if (wasA) {
            confirmSwitch(R.string.b_switch_b_title, R.string.b_switch_b_msg, apply);
        } else {
            apply.run();
        }
    }

    /** B 模式下还要不要主界面弹会话列表：已开 B、有凭证、但当前档案没选会话。 */
    private boolean needSessionAfterSwitch() {
        return hostStore.isEnabled()
                && hostStore.hasCredentials()
                && TextUtils.isEmpty(hostStore.getSessionId());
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
