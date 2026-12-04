package com.czz.dsh_app.activity;

import android.content.DialogInterface;
import android.text.Editable;
import android.text.InputType;
import android.text.TextUtils;
import android.text.TextWatcher;
import android.view.View;
import android.view.ViewGroup;
import android.view.inputmethod.EditorInfo;
import android.widget.Button;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.Toast;

import androidx.activity.OnBackPressedCallback;
import androidx.annotation.NonNull;
import androidx.appcompat.app.AlertDialog;
import androidx.core.graphics.Insets;
import androidx.core.view.ViewCompat;
import androidx.core.view.WindowInsetsCompat;
import androidx.drawerlayout.widget.DrawerLayout;
import androidx.lifecycle.ViewModelProvider;
import androidx.recyclerview.widget.LinearLayoutManager;

import com.czz.dsh_app.R;
import com.czz.dsh_app.model.ApprovalDecision;
import com.czz.dsh_app.model.ApprovalRequest;
import com.czz.dsh_app.model.ChatError;
import com.czz.dsh_app.model.ChatMessage;
import com.czz.dsh_app.chat.ChatTransport;
import com.czz.dsh_app.model.ChatUiState;
import com.czz.dsh_app.viewmodel.ChatViewModel;
import com.czz.dsh_app.config.ApiKeyStore;
import com.czz.dsh_app.config.BHostStore;
import com.czz.dsh_app.databinding.ActivityMainBinding;
import com.czz.dsh_app.net.DeepSeekDirectTransport;
import com.czz.dsh_app.net.DshHostClient;
import com.czz.dsh_app.net.DshHostTransport;
import com.czz.dsh_app.model.DshSessionSummary;
import com.czz.dsh_app.ui.DrawerSessionAdapter;
import com.czz.dsh_app.ui.MessageAdapter;
import com.google.android.material.dialog.MaterialAlertDialogBuilder;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

public class MainActivity extends BaseActivity<ActivityMainBinding> {

    private ApiKeyStore apiKeyStore;
    private BHostStore hostStore;
    private boolean hostMode;
    private String pendingSessionId;
    private String pendingSessionTitle;
    private ChatViewModel chatViewModel;
    private MessageAdapter messageAdapter;
    private DrawerSessionAdapter drawerSessionAdapter;

    @Override
    protected ActivityMainBinding inflateBinding() {
        return ActivityMainBinding.inflate(getLayoutInflater());
    }

    @Override
    protected void initView() {
        applySystemBarInsets(binding.contentRoot);
        ViewCompat.setOnApplyWindowInsetsListener(binding.drawerPanel, (view, insets) -> {
            Insets bars = insets.getInsets(WindowInsetsCompat.Type.systemBars()
                    | WindowInsetsCompat.Type.displayCutout());
            view.setPadding(0, bars.top, 0, bars.bottom);
            return insets;
        });
        ViewCompat.requestApplyInsets(binding.drawerPanel);

        messageAdapter = new MessageAdapter();
        binding.rvMessages.setLayoutManager(new LinearLayoutManager(this));
        binding.rvMessages.setAdapter(messageAdapter);
        binding.tvStreaming.setVisibility(View.GONE);

        drawerSessionAdapter = new DrawerSessionAdapter(this::onSessionSelected);
        binding.rvSessions.setLayoutManager(new LinearLayoutManager(this));
        binding.rvSessions.setAdapter(drawerSessionAdapter);
        binding.drawerRoot.addDrawerListener(new DrawerLayout.SimpleDrawerListener() {
            @Override
            public void onDrawerOpened(@NonNull View drawerView) {
                refreshSessions();
            }
        });
        binding.toolbar.setNavigationContentDescription(R.string.menu_open_sessions);
        binding.tvDrawerEmpty.setVisibility(View.GONE);
    }

    @Override
    protected void initData() {
        apiKeyStore = new ApiKeyStore(this);
        hostStore = new BHostStore(this);
        hostMode = hostStore.isReady();
        chatViewModel = new ViewModelProvider(this,
                new ChatViewModel.Factory(this::createTransport))
                .get(ChatViewModel.class);
        chatViewModel.getState().observe(this, this::render);
        binding.toolbar.setTitle(sessionLabel());
        updateConnectionInfo();
        if (!hostMode && !apiKeyStore.hasApiKey()) {
            showApiKeyDialog();
        }
    }

    private ChatTransport createTransport() {
        if (hostMode) {
            return new DshHostTransport(
                    new DshHostClient(hostStore.getHost(), hostStore.getToken()),
                    hostStore.getSessionId());
        }
        return new DeepSeekDirectTransport(apiKeyStore);
    }

    @Override
    protected void initListener() {
        binding.toolbar.setNavigationOnClickListener(v -> openSessionsDrawer());
        binding.toolbar.setOnClickListener(v -> openSessionsDrawer());
        binding.btnDrawerHost.setOnClickListener(v -> showHostDialog());
        binding.btnDrawerApiKey.setOnClickListener(v -> showApiKeyDialog());
        binding.btnSend.setOnClickListener(v -> sendCurrentInput());
        binding.btnStop.setOnClickListener(v -> chatViewModel.cancel());
        binding.btnApprovalAllow.setOnClickListener(v ->
                chatViewModel.answerApproval(ApprovalDecision.ALLOW_ONCE));
        binding.btnApprovalReject.setOnClickListener(v ->
                chatViewModel.answerApproval(ApprovalDecision.REJECT));
        getOnBackPressedDispatcher().addCallback(this, new OnBackPressedCallback(true) {
            @Override
            public void handleOnBackPressed() {
                if (binding.drawerRoot.isDrawerOpen(binding.drawerPanel)) {
                    binding.drawerRoot.closeDrawer(binding.drawerPanel);
                } else {
                    setEnabled(false);
                    getOnBackPressedDispatcher().onBackPressed();
                }
            }
        });
        binding.etInput.addTextChangedListener(new TextWatcher() {
            @Override
            public void beforeTextChanged(CharSequence s, int start, int count, int after) {
            }

            @Override
            public void onTextChanged(CharSequence s, int start, int before, int count) {
            }

            @Override
            public void afterTextChanged(Editable s) {
                updateSendEnabled();
            }
        });
        binding.etInput.setOnEditorActionListener((v, actionId, event) -> {
            if (actionId == EditorInfo.IME_ACTION_SEND) {
                sendCurrentInput();
                return true;
            }
            return false;
        });
    }

    private void sendCurrentInput() {
        if (!hostMode && !apiKeyStore.hasApiKey()) {
            showApiKeyDialog();
            return;
        }
        if (hostMode && !hostStore.isReady()) {
            showHostDialog();
            return;
        }
        String text = binding.etInput.getText().toString();
        if (TextUtils.isEmpty(text.trim())) {
            return;
        }
        binding.etInput.setText("");
        chatViewModel.send(text);
    }

    private void render(ChatUiState state) {
        if (state == null) {
            return;
        }

        binding.toolbar.setTitle(sessionLabel());
        binding.toolbar.setSubtitle(statusText(state));
        binding.btnStop.setVisibility(state.canCancel() ? View.VISIBLE : View.GONE);
        renderApproval(state.getPendingApproval());

        List<ChatMessage> completed = new ArrayList<>();
        ChatMessage streaming = null;
        for (ChatMessage message : state.getMessages()) {
            if (message.isStreaming()) {
                streaming = message;
            } else {
                completed.add(message);
            }
        }
        messageAdapter.submitList(completed);
        if (!completed.isEmpty()) {
            int last = completed.size() - 1;
            binding.rvMessages.post(() -> binding.rvMessages.scrollToPosition(last));
        }

        if (streaming != null && !streaming.getContent().isEmpty()) {
            binding.tvStreaming.setVisibility(View.VISIBLE);
            binding.tvStreaming.setText(streaming.getContent());
        } else {
            binding.tvStreaming.setVisibility(View.GONE);
            binding.tvStreaming.setText("");
        }

        updateSendEnabled();
    }

    private void renderApproval(ApprovalRequest pending) {
        if (pending == null) {
            binding.approvalCard.setVisibility(View.GONE);
            return;
        }
        binding.approvalCard.setVisibility(View.VISIBLE);
        String toolName = pending.getToolName();
        binding.tvApprovalTitle.setText(toolName.isEmpty()
                ? getString(R.string.approval_title)
                : getString(R.string.approval_tool, toolName));
        String reason = pending.displayText();
        binding.tvApprovalReason.setText(reason.isEmpty()
                ? getString(R.string.approval_no_reason)
                : reason);
    }

    private void updateSendEnabled() {
        ChatUiState state = chatViewModel.getState().getValue();
        boolean canSend = state != null && state.canSend();
        boolean hasText = !binding.etInput.getText().toString().trim().isEmpty();
        binding.btnSend.setEnabled(canSend && hasText);
    }

    private String statusText(ChatUiState state) {
        switch (state.getStatus()) {
            case CONNECTING:
                return getString(R.string.chat_status_connecting);
            case STREAMING:
                return getString(R.string.chat_status_streaming);
            case COMPLETED:
                return getString(R.string.chat_status_completed);
            case CANCELLED:
                return getString(R.string.chat_status_cancelled);
            case ERROR:
                ChatError error = state.getError();
                return error == null ? getString(R.string.chat_status_error) : error.getMessage();
            case IDLE:
            default:
                return getString(R.string.chat_status_idle);
        }
    }

    private void showApiKeyDialog() {
        EditText input = new EditText(this);
        input.setHint(R.string.api_key_hint);
        input.setSingleLine(true);
        input.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_PASSWORD);
        input.setImportantForAutofill(View.IMPORTANT_FOR_AUTOFILL_NO);
        input.setSaveEnabled(false);
        input.setText(apiKeyStore.getApiKey());
        input.setSelection(input.getText().length());

        FrameLayout container = new FrameLayout(this);
        int horizontalPadding = (int) (24 * getResources().getDisplayMetrics().density);
        container.setPadding(horizontalPadding, 0, horizontalPadding, 0);
        container.addView(input, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT));

        AlertDialog dialog = new MaterialAlertDialogBuilder(this)
                .setTitle(R.string.api_key_title)
                .setView(container)
                .setPositiveButton(R.string.api_key_save, null)
                .setNegativeButton(android.R.string.cancel, null)
                .create();

        dialog.setOnShowListener(ignored -> dialog.getButton(DialogInterface.BUTTON_POSITIVE)
                .setOnClickListener(v -> {
                    String apiKey = input.getText().toString().trim();
                    if (TextUtils.isEmpty(apiKey)) {
                        input.setError(getString(R.string.api_key_empty));
                        return;
                    }
                    apiKeyStore.saveApiKey(apiKey);
                    updateConnectionInfo();
                    Toast.makeText(this, R.string.api_key_saved, Toast.LENGTH_SHORT).show();
                    dialog.dismiss();
                }));
        dialog.show();
    }

    /**
     * recreate() 默认保留 ViewModel；切换 B 会话时必须主动清掉旧会话状态。
     */
    private void resetChatState() {
        getViewModelStore().clear();
    }

    private void showHostDialog() {
        LinearLayout container = new LinearLayout(this);
        container.setOrientation(LinearLayout.VERTICAL);
        int pad = dp(24);
        container.setPadding(pad, 0, pad, 0);

        EditText hostInput = new EditText(this);
        hostInput.setHint(R.string.b_host_url);
        hostInput.setSingleLine(true);
        hostInput.setImportantForAutofill(View.IMPORTANT_FOR_AUTOFILL_NO);
        hostInput.setText(hostStore.getHost());

        EditText tokenInput = new EditText(this);
        tokenInput.setHint(R.string.b_host_token);
        tokenInput.setSingleLine(true);
        tokenInput.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_PASSWORD);
        tokenInput.setImportantForAutofill(View.IMPORTANT_FOR_AUTOFILL_NO);
        tokenInput.setSaveEnabled(false);
        tokenInput.setText(hostStore.getToken());

        TextView sessionText = new TextView(this);
        pendingSessionId = hostStore.getSessionId();
        pendingSessionTitle = hostStore.getSessionTitle();
        sessionText.setText(pendingSessionTitle.isEmpty()
                ? getString(R.string.b_host_session_none)
                : pendingSessionTitle);
        sessionText.setPadding(0, dp(8), 0, dp(8));

        Button loadButton = new Button(this);
        loadButton.setText(R.string.b_host_load);
        loadButton.setAllCaps(false);

        container.addView(hostInput, matchWrap());
        container.addView(tokenInput, matchWrap());
        container.addView(sessionText, matchWrap());
        container.addView(loadButton, matchWrap());

        AlertDialog dialog = new MaterialAlertDialogBuilder(this)
                .setTitle(R.string.b_host_title)
                .setView(container)
                .setPositiveButton(R.string.b_host_enable, null)
                .setNegativeButton(android.R.string.cancel, null)
                .setNeutralButton(R.string.b_host_clear, null)
                .create();

        loadButton.setOnClickListener(v -> loadSessions(
                hostInput.getText().toString().trim(),
                tokenInput.getText().toString().trim(),
                sessionText,
                loadButton));

        dialog.setOnShowListener(ignored -> {
            dialog.getButton(DialogInterface.BUTTON_POSITIVE).setOnClickListener(v -> {
                String token = tokenInput.getText().toString().trim();
                if (TextUtils.isEmpty(token)) {
                    tokenInput.setError(getString(R.string.b_host_need_token));
                    return;
                }
                if (TextUtils.isEmpty(pendingSessionId)) {
                    Toast.makeText(this, R.string.b_host_need_session, Toast.LENGTH_SHORT).show();
                    return;
                }
                hostStore.save(hostInput.getText().toString().trim(), token,
                        pendingSessionId, pendingSessionTitle);
                hostMode = true;
                Toast.makeText(this, R.string.b_host_saved, Toast.LENGTH_SHORT).show();
                dialog.dismiss();
                resetChatState();
                recreate();
            });
            dialog.getButton(DialogInterface.BUTTON_NEUTRAL).setOnClickListener(v -> {
                hostStore.clear();
                hostMode = false;
                Toast.makeText(this, R.string.b_host_cleared, Toast.LENGTH_SHORT).show();
                dialog.dismiss();
                resetChatState();
                recreate();
            });
        });
        dialog.show();
    }

    private void loadSessions(String host, String token, TextView sessionText, Button loadButton) {
        if (TextUtils.isEmpty(token)) {
            Toast.makeText(this, R.string.b_host_need_token, Toast.LENGTH_SHORT).show();
            return;
        }
        loadButton.setEnabled(false);
        loadButton.setText(R.string.b_host_loading);
        new Thread(() -> {
            DshHostClient client = new DshHostClient(host, token);
            try {
                List<DshSessionSummary> sessions = client.listSessions();
                runOnUiThread(() -> {
                    loadButton.setEnabled(true);
                    loadButton.setText(R.string.b_host_load);
                    showSessionPicker(sessions, sessionText);
                });
            } catch (Exception error) {
                runOnUiThread(() -> {
                    loadButton.setEnabled(true);
                    loadButton.setText(R.string.b_host_load);
                    Toast.makeText(this,
                            getString(R.string.b_host_load_failed, error.getMessage()),
                            Toast.LENGTH_LONG).show();
                });
            } finally {
                client.close();
            }
        }, "dsh-list-sessions").start();
    }

    private void showSessionPicker(List<DshSessionSummary> sessions, TextView sessionText) {
        if (sessions.isEmpty()) {
            Toast.makeText(this, R.string.b_host_load_failed, Toast.LENGTH_SHORT).show();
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
                    sessionText.setText(pendingSessionTitle);
                })
                .show();
    }

    private LinearLayout.LayoutParams matchWrap() {
        return new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT);
    }

    private int dp(int value) {
        return (int) (value * getResources().getDisplayMetrics().density);
    }

    private void updateConnectionInfo() {
        if (hostMode) {
            binding.tvDrawerMode.setText(getString(R.string.b_host_mode, hostStore.getHost()));
            return;
        }
        binding.tvDrawerMode.setText(apiKeyStore.hasApiKey()
                ? R.string.api_key_is_set
                : R.string.api_key_not_set);
    }

    private String sessionLabel() {
        if (!hostMode) {
            return getString(R.string.chat_title);
        }
        String title = hostStore.getSessionTitle();
        return TextUtils.isEmpty(title) ? hostStore.getSessionId() : title;
    }

    private void openSessionsDrawer() {
        binding.drawerRoot.openDrawer(binding.drawerPanel);
    }

    private void refreshSessions() {
        if (!hostMode || !hostStore.isReady()) {
            drawerSessionAdapter.submitList(Collections.emptyList(), "");
            binding.tvDrawerEmpty.setVisibility(View.VISIBLE);
            return;
        }
        String host = hostStore.getHost();
        String token = hostStore.getToken();
        new Thread(() -> {
            DshHostClient client = new DshHostClient(host, token);
            try {
                List<DshSessionSummary> sessions = client.listSessions();
                runOnUiThread(() -> {
                    drawerSessionAdapter.submitList(sessions, hostStore.getSessionId());
                    binding.tvDrawerEmpty.setVisibility(
                            sessions.isEmpty() ? View.VISIBLE : View.GONE);
                });
            } catch (Exception error) {
                runOnUiThread(() -> Toast.makeText(this,
                        getString(R.string.b_host_load_failed, error.getMessage()),
                        Toast.LENGTH_LONG).show());
            } finally {
                client.close();
            }
        }, "dsh-drawer-sessions").start();
    }

    private void onSessionSelected(DshSessionSummary session) {
        String sessionId = session.getSessionId();
        if (TextUtils.equals(sessionId, hostStore.getSessionId())) {
            binding.drawerRoot.closeDrawer(binding.drawerPanel);
            return;
        }
        String title = session.getTitle().isEmpty() ? sessionId : session.getTitle();
        hostStore.save(hostStore.getHost(), hostStore.getToken(), sessionId, title);
        binding.drawerRoot.closeDrawer(binding.drawerPanel);
        resetChatState();
        recreate();
    }
}
