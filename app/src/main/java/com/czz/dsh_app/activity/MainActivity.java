package com.czz.dsh_app.activity;

import android.content.Intent;
import android.text.Editable;
import android.text.TextUtils;
import android.text.TextWatcher;
import android.view.View;
import android.view.inputmethod.EditorInfo;
import android.widget.Toast;

import androidx.activity.OnBackPressedCallback;
import androidx.activity.result.ActivityResultLauncher;
import androidx.activity.result.contract.ActivityResultContracts;
import androidx.annotation.NonNull;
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
import com.czz.dsh_app.model.ConnectionState;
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
    private ActivityResultLauncher<Intent> settingsLauncher;
    private ChatViewModel chatViewModel;
    private MessageAdapter messageAdapter;
    private DrawerSessionAdapter drawerSessionAdapter;
    private ConnectionState connectionState = ConnectionState.NOT_CONFIGURED;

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
        settingsLauncher = registerForActivityResult(
                new ActivityResultContracts.StartActivityForResult(),
                result -> {
                    if (result.getResultCode() != RESULT_OK) {
                        return;
                    }
                    if (binding.drawerRoot.isDrawerOpen(binding.drawerPanel)) {
                        binding.drawerRoot.closeDrawer(binding.drawerPanel, false);
                    }
                    hostMode = hostStore.isReady();
                    resetChatState();
                    recreate();
                });
        chatViewModel = new ViewModelProvider(this,
                new ChatViewModel.Factory(this::createTransport))
                .get(ChatViewModel.class);
        chatViewModel.getState().observe(this, this::render);
        chatViewModel.getConnection().observe(this, this::renderConnection);
        // A ViewModel kept across recreation (rotation) already carries the real
        // connection state; only a fresh ViewModel (initial launch / settings round-trip)
        // needs its initial state derived from the current configuration.
        if (chatViewModel.getConnection().getValue() == ConnectionState.NOT_CONFIGURED) {
            if (hostMode) {
                chatViewModel.setConnection(ConnectionState.CONNECTING);
            } else if (apiKeyStore.hasApiKey()) {
                chatViewModel.setConnection(ConnectionState.READY);
            }
        }
        binding.drawerRoot.post(() -> {
            if (binding.drawerRoot.isDrawerOpen(binding.drawerPanel)) {
                refreshSessions();
            }
        });
        binding.toolbar.setTitle(sessionLabel());
        updateConnectionInfo();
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
        binding.btnDrawerSettings.setOnClickListener(v -> openSettings());
        binding.btnEmptyA.setOnClickListener(v -> openSettings());
        binding.btnEmptyB.setOnClickListener(v -> openSettings());
        binding.cardEmptyA.setOnClickListener(v -> openSettings());
        binding.cardEmptyB.setOnClickListener(v -> openSettings());
        binding.btnRetry.setOnClickListener(v -> {
            resetChatState();
            recreate();
        });
        binding.btnConnectionSettings.setOnClickListener(v -> openSettings());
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
        if (connectionState == ConnectionState.NOT_CONFIGURED
                || connectionState == ConnectionState.AUTH_FAILED
                || (!hostMode && !apiKeyStore.hasApiKey())
                || (hostMode && !hostStore.isReady())) {
            openSettings();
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
        binding.toolbar.setSubtitle(subtitleText(state));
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
        applyConnectionUi();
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

    private void renderConnection(ConnectionState connection) {
        if (connection == null) {
            return;
        }
        connectionState = connection;
        applyConnectionUi();
        ChatUiState state = chatViewModel.getState().getValue();
        if (state != null) {
            binding.toolbar.setSubtitle(subtitleText(state));
        }
    }

    private void applyConnectionUi() {
        ChatUiState state = chatViewModel.getState().getValue();
        boolean hasMessages = state != null && !state.getMessages().isEmpty();
        boolean busy = state != null && state.isBusy();
        boolean show = !busy && !hasMessages && connectionState != ConnectionState.READY;
        binding.emptyState.setVisibility(show ? View.VISIBLE : View.GONE);
        binding.rvMessages.setVisibility(show ? View.GONE : View.VISIBLE);
        if (!show) {
            return;
        }
        boolean needsConfig = connectionState == ConnectionState.NOT_CONFIGURED;
        binding.cardEmptyA.setVisibility(needsConfig ? View.VISIBLE : View.GONE);
        binding.cardEmptyB.setVisibility(needsConfig ? View.VISIBLE : View.GONE);
        if (needsConfig) {
            binding.tvEmptyTitle.setText(R.string.empty_title);
        } else {
            binding.tvEmptyTitle.setText(connectionTitle(connectionState));
        }
        boolean canRetry = connectionState == ConnectionState.DISCONNECTED
                || connectionState == ConnectionState.AUTH_FAILED
                || connectionState == ConnectionState.ERROR;
        binding.connectionActions.setVisibility(canRetry ? View.VISIBLE : View.GONE);
    }

    private CharSequence subtitleText(ChatUiState state) {
        if (state != null && state.isBusy()) {
            return statusText(state);
        }
        switch (connectionState) {
            case NOT_CONFIGURED:
                return getString(R.string.connection_not_configured);
            case CONNECTING:
                return getString(R.string.connection_connecting);
            case DISCONNECTED:
                return getString(R.string.connection_disconnected);
            case AUTH_FAILED:
                return getString(R.string.connection_auth_failed);
            case ERROR:
                return getString(R.string.connection_error);
            case READY:
            default:
                return state == null ? getString(R.string.chat_status_idle) : statusText(state);
        }
    }

    private String connectionTitle(ConnectionState connection) {
        switch (connection) {
            case DISCONNECTED:
                return getString(R.string.connection_disconnected);
            case AUTH_FAILED:
                return getString(R.string.connection_auth_failed);
            case ERROR:
                return getString(R.string.connection_error);
            case CONNECTING:
                return getString(R.string.connection_connecting);
            default:
                return getString(R.string.empty_title);
        }
    }

    /**
     * recreate() 默认保留 ViewModel；切换 B 会话时必须主动清掉旧会话状态。
     */
    private void resetChatState() {
        getViewModelStore().clear();
    }

    private void openSettings() {
        settingsLauncher.launch(new Intent(this, SettingsActivity.class));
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
            binding.tvDrawerEmpty.setText(R.string.drawer_no_sessions_a);
            binding.tvDrawerEmpty.setVisibility(View.VISIBLE);
            return;
        }
        binding.tvDrawerEmpty.setText(R.string.drawer_sessions_loading);
        binding.tvDrawerEmpty.setVisibility(View.VISIBLE);
        String host = hostStore.getHost();
        String token = hostStore.getToken();
        new Thread(() -> {
            DshHostClient client = new DshHostClient(host, token);
            try {
                List<DshSessionSummary> sessions = client.listSessions();
                runOnUiThread(() -> {
                    drawerSessionAdapter.submitList(sessions, hostStore.getSessionId());
                    if (sessions.isEmpty()) {
                        binding.tvDrawerEmpty.setText(R.string.drawer_no_sessions);
                        binding.tvDrawerEmpty.setVisibility(View.VISIBLE);
                    } else {
                        binding.tvDrawerEmpty.setVisibility(View.GONE);
                    }
                });
            } catch (Exception error) {
                runOnUiThread(() -> {
                    binding.tvDrawerEmpty.setText(getString(R.string.b_host_load_failed,
                            error.getMessage()));
                    binding.tvDrawerEmpty.setVisibility(View.VISIBLE);
                    Toast.makeText(this,
                            getString(R.string.b_host_load_failed, error.getMessage()),
                            Toast.LENGTH_LONG).show();
                });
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
