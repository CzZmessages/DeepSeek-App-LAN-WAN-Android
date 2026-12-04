package com.czz.dsh_app.activity;

import android.text.TextUtils;
import android.widget.Toast;

import com.czz.dsh_app.R;
import com.czz.dsh_app.config.ApiKeyStore;
import com.czz.dsh_app.config.BHostStore;
import com.czz.dsh_app.databinding.ActivitySettingsBinding;
import com.czz.dsh_app.model.DshSessionSummary;
import com.czz.dsh_app.net.DshHostClient;
import com.google.android.material.dialog.MaterialAlertDialogBuilder;

import java.util.List;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * 配置页：A 直连 API Key 与 B DSH Host 的连接参数都收在这里。
 * 保存/清除后 setResult(RESULT_OK)，由 MainActivity 重建连接。
 */
public final class SettingsActivity extends BaseActivity<ActivitySettingsBinding> {

    private final AtomicBoolean loadingSessions = new AtomicBoolean(false);

    private ApiKeyStore apiKeyStore;
    private BHostStore hostStore;
    private String pendingSessionId;
    private String pendingSessionTitle;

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

        if (apiKeyStore.hasApiKey()) {
            binding.etApiKey.setText(apiKeyStore.getApiKey());
        }
        binding.etHost.setText(hostStore.getHost());
        binding.etToken.setText(hostStore.getToken());
        binding.tvSessionLabel.setText(TextUtils.isEmpty(pendingSessionTitle)
                ? getString(R.string.b_host_session_none)
                : pendingSessionTitle);
        binding.tvApiKeyStatus.setText(apiKeyStore.hasApiKey()
                ? R.string.api_key_is_set
                : R.string.api_key_not_set);
        binding.tvBStatus.setText(hostStore.isReady()
                ? getString(R.string.b_host_mode, hostStore.getHost())
                : "");
    }

    @Override
    protected void initListener() {
        binding.btnApiSave.setOnClickListener(v -> saveApiKey());
        binding.btnLoadSessions.setOnClickListener(v -> loadSessions());
        binding.btnBEnable.setOnClickListener(v -> enableB());
        binding.btnBClear.setOnClickListener(v -> clearB());
    }

    private void saveApiKey() {
        String apiKey = text(binding.etApiKey);
        if (TextUtils.isEmpty(apiKey)) {
            binding.etApiKey.setError(getString(R.string.api_key_empty));
            return;
        }
        apiKeyStore.saveApiKey(apiKey);
        Toast.makeText(this, R.string.api_key_saved, Toast.LENGTH_SHORT).show();
        setResult(RESULT_OK);
        finish();
    }

    private void enableB() {
        String host = text(binding.etHost);
        String token = text(binding.etToken);
        if (TextUtils.isEmpty(token)) {
            binding.etToken.setError(getString(R.string.b_host_need_token));
            return;
        }
        if (TextUtils.isEmpty(pendingSessionId)) {
            Toast.makeText(this, R.string.b_host_need_session, Toast.LENGTH_SHORT).show();
            return;
        }
        hostStore.save(host, token, pendingSessionId, pendingSessionTitle);
        Toast.makeText(this, R.string.b_host_saved, Toast.LENGTH_SHORT).show();
        setResult(RESULT_OK);
        finish();
    }

    private void clearB() {
        hostStore.clear();
        Toast.makeText(this, R.string.b_host_cleared, Toast.LENGTH_SHORT).show();
        setResult(RESULT_OK);
        finish();
    }

    private void loadSessions() {
        String host = text(binding.etHost);
        String token = text(binding.etToken);
        if (TextUtils.isEmpty(token)) {
            binding.etToken.setError(getString(R.string.b_host_need_token));
            return;
        }
        if (!loadingSessions.compareAndSet(false, true)) {
            return;
        }
        binding.btnLoadSessions.setEnabled(false);
        binding.btnLoadSessions.setText(R.string.b_host_loading);
        new Thread(() -> {
            DshHostClient client = new DshHostClient(host, token);
            try {
                List<DshSessionSummary> sessions = client.listSessions();
                runOnUiThread(() -> {
                    finishLoading();
                    showSessionPicker(sessions);
                });
            } catch (Exception error) {
                runOnUiThread(() -> {
                    finishLoading();
                    Toast.makeText(this,
                            getString(R.string.b_host_load_failed, error.getMessage()),
                            Toast.LENGTH_LONG).show();
                });
            } finally {
                client.close();
            }
        }, "dsh-settings-sessions").start();
    }

    private void finishLoading() {
        loadingSessions.set(false);
        if (isFinishing() || isDestroyed()) {
            return;
        }
        binding.btnLoadSessions.setEnabled(true);
        binding.btnLoadSessions.setText(R.string.b_host_load);
    }

    private void showSessionPicker(List<DshSessionSummary> sessions) {
        if (sessions.isEmpty()) {
            Toast.makeText(this, getString(R.string.b_host_load_failed,
                    getString(R.string.drawer_no_sessions)), Toast.LENGTH_SHORT).show();
            return;
        }
        String[] labels = new String[sessions.size()];
        for (int i = 0; i < sessions.size(); i++) {
            DshSessionSummary session = sessions.get(i);
            String title = session.getTitle().isEmpty() ? session.getSessionId() : session.getTitle();
            labels[i] = session.isRunning() ? title + " · 运行中" : title;
        }
        new MaterialAlertDialogBuilder(this)
                .setTitle(R.string.b_host_session)
                .setItems(labels, (dialog, which) -> {
                    DshSessionSummary session = sessions.get(which);
                    pendingSessionId = session.getSessionId();
                    pendingSessionTitle = session.getTitle().isEmpty()
                            ? session.getSessionId()
                            : session.getTitle();
                    binding.tvSessionLabel.setText(pendingSessionTitle);
                })
                .show();
    }

    private static String text(android.widget.EditText input) {
        return input.getText() == null ? "" : input.getText().toString().trim();
    }
}
