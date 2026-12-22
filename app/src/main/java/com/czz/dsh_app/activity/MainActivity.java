package com.czz.dsh_app.activity;

import android.content.Intent;
import android.text.Editable;
import android.text.TextUtils;
import android.text.TextWatcher;
import android.view.View;
import android.view.inputmethod.EditorInfo;
import android.widget.EditText;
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
import androidx.recyclerview.widget.RecyclerView;

import com.czz.dsh_app.R;
import com.czz.dsh_app.data.ConversationStore;
import com.czz.dsh_app.model.ApprovalDecision;
import com.czz.dsh_app.model.ApprovalRequest;
import com.czz.dsh_app.model.ChatError;
import com.czz.dsh_app.model.ChatMessage;
import com.czz.dsh_app.chat.ChatTransport;
import com.czz.dsh_app.model.ChatUiState;
import com.czz.dsh_app.model.ConnectionState;
import com.czz.dsh_app.model.ConversationSummary;
import com.czz.dsh_app.viewmodel.ChatViewModel;
import com.czz.dsh_app.config.ApiKeyStore;
import com.czz.dsh_app.config.BHostStore;
import com.czz.dsh_app.databinding.ActivityMainBinding;
import com.czz.dsh_app.net.DeepSeekDirectTransport;
import com.czz.dsh_app.net.DshHostClient;
import com.czz.dsh_app.net.DshHostTransport;
import com.czz.dsh_app.model.DshSessionSummary;
import com.czz.dsh_app.ui.ConversationAdapter;
import com.czz.dsh_app.ui.DrawerSessionAdapter;
import com.czz.dsh_app.ui.MessageAdapter;
import com.google.android.material.dialog.MaterialAlertDialogBuilder;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicBoolean;

public class MainActivity extends BaseActivity<ActivityMainBinding> {

    private ApiKeyStore apiKeyStore;
    private BHostStore hostStore;
    private boolean hostMode;
    private ActivityResultLauncher<Intent> settingsLauncher;
    private ChatViewModel chatViewModel;
    private MessageAdapter messageAdapter;
    private DrawerSessionAdapter drawerSessionAdapter;
    private ConversationAdapter conversationAdapter;
    private ConnectionState connectionState = ConnectionState.NOT_CONFIGURED;
    /** B 模式抽屉会话列表请求闸门：同一时刻只允许一个 session/list 在途。 */
    private final AtomicBoolean loadingSessions = new AtomicBoolean(false);
    /** 跨 recreate 传递：设置页返回“已登录但未选会话”时，回主界面自动打开抽屉。 */
    private static boolean pendingOpenDrawer;
    /** 上一次渲染的已完成消息，用来区分分页 prepend 与正常 append。 */
    private List<ChatMessage> lastCompleted = new ArrayList<>();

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
        binding.rvMessages.addOnScrollListener(new RecyclerView.OnScrollListener() {
            @Override
            public void onScrolled(@NonNull RecyclerView recyclerView, int dx, int dy) {
                maybeLoadOlder();
            }
        });
        binding.tvStreaming.setVisibility(View.GONE);

        drawerSessionAdapter = new DrawerSessionAdapter(this::onSessionSelected);
        conversationAdapter = new ConversationAdapter(new ConversationAdapter.Listener() {
            @Override
            public void onOpen(ConversationSummary conversation) {
                onConversationSelected(conversation);
            }

            @Override
            public void onMenu(ConversationSummary conversation) {
                onConversationMenu(conversation);
            }
        });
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
                    Intent data = result.getData();
                    pendingOpenDrawer = data != null
                            && data.getBooleanExtra(SettingsActivity.EXTRA_NEED_SESSION, false);
                    if (binding.drawerRoot.isDrawerOpen(binding.drawerPanel)) {
                        binding.drawerRoot.closeDrawer(binding.drawerPanel, false);
                    }
                    hostMode = hostStore.isReady();
                    resetChatState();
                    recreate();
                });
        ConversationStore conversationStore = isAMode()
                ? ConversationStore.forContext(this) : null;
        chatViewModel = new ViewModelProvider(this,
                new ChatViewModel.Factory(this::createTransport, conversationStore))
                .get(ChatViewModel.class);
        chatViewModel.getState().observe(this, this::render);
        chatViewModel.getConnection().observe(this, this::renderConnection);
        chatViewModel.getConversations().observe(this, this::renderConversationList);
        applyDrawerForMode();
        // A ViewModel kept across recreation (rotation) already carries the real
        // connection state; only a fresh ViewModel (initial launch / settings round-trip)
        // needs its initial state derived from the current configuration.
        if (chatViewModel.getConnection().getValue() == ConnectionState.NOT_CONFIGURED) {
            if (hostStore.isEnabled() && hostStore.hasCredentials()
                    && TextUtils.isEmpty(hostStore.getSessionId())) {
                chatViewModel.setConnection(ConnectionState.NEED_SESSION);
            } else if (hostMode) {
                chatViewModel.setConnection(ConnectionState.CONNECTING);
            } else if (apiKeyStore.hasApiKey()) {
                chatViewModel.setConnection(ConnectionState.READY);
            }
        }
        binding.drawerRoot.post(() -> {
            if (pendingOpenDrawer) {
                pendingOpenDrawer = false;
                openSessionsDrawer();
            } else if (binding.drawerRoot.isDrawerOpen(binding.drawerPanel)) {
                refreshSessions();
            }
        });
        binding.toolbar.setTitle(sessionLabel());
        updateConnectionInfo();
    }

    private ChatTransport createTransport() {
        if (hostMode) {
            return new DshHostTransport(
                    createHostClient(hostStore.getHost(), hostStore.getToken(), hostStore.getCookie()),
                    hostStore.getSessionId());
        }
        return new DeepSeekDirectTransport(apiKeyStore);
    }

    /** 扫码登录用 Cookie，手填用 token；两者都有时以 Cookie 为准（Cookie 与 authority 绑定）。 */
    private static DshHostClient createHostClient(String host, String token, String cookie) {
        return TextUtils.isEmpty(cookie)
                ? new DshHostClient(host, token)
                : DshHostClient.withCookie(host, cookie);
    }

    @Override
    protected void initListener() {
        binding.toolbar.setNavigationOnClickListener(v -> openSessionsDrawer());
        binding.toolbar.setOnClickListener(v -> openSessionsDrawer());
        binding.btnDrawerSettings.setOnClickListener(v -> openSettings());
        binding.btnDrawerNew.setOnClickListener(v -> startNewConversation());
        // 抽屉空态/失败态文案可点击重试：B 模式重新拉 Host 列表，A 模式重读本地会话。
        binding.tvDrawerEmpty.setOnClickListener(v -> refreshSessions());
        binding.btnEmptyA.setOnClickListener(v -> openSettings());
        binding.btnEmptyB.setOnClickListener(v -> openSettings());
        binding.cardEmptyA.setOnClickListener(v -> openSettings());
        binding.cardEmptyB.setOnClickListener(v -> openSettings());
        binding.btnRetry.setOnClickListener(v -> {
            resetChatState();
            recreate();
        });
        binding.btnConnectionSettings.setOnClickListener(v -> {
            if (connectionState == ConnectionState.NEED_SESSION) {
                openSessionsDrawer();
            } else {
                openSettings();
            }
        });
        binding.btnSend.setOnClickListener(v -> sendCurrentInput());
        binding.btnStop.setOnClickListener(v -> chatViewModel.cancel());
        binding.btnLoadOlder.setOnClickListener(v -> chatViewModel.loadOlderHistory());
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
        if (connectionState == ConnectionState.NEED_SESSION) {
            openSessionsDrawer();
            return;
        }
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
        if (isAMode() && conversationAdapter != null) {
            conversationAdapter.setSelected(chatViewModel.getCurrentConversationId());
        }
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
        renderOlderMessages(completed);
        renderOlderBar(state);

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

    /** 提交已完成消息列表：分页 prepend 保持当前可见位置，正常 append 滚到底部。 */
    private void renderOlderMessages(List<ChatMessage> completed) {
        int oldSize = lastCompleted.size();
        int added = completed.size() - oldSize;
        boolean prepend = oldSize > 0 && added > 0
                && sameMessage(lastCompleted.get(0), completed.get(added))
                && sameMessage(lastCompleted.get(oldSize - 1),
                        completed.get(completed.size() - 1));
        LinearLayoutManager layoutManager = null;
        int anchorPosition = RecyclerView.NO_POSITION;
        int anchorOffset = 0;
        if (prepend) {
            layoutManager = (LinearLayoutManager) binding.rvMessages.getLayoutManager();
            if (layoutManager != null) {
                anchorPosition = layoutManager.findFirstVisibleItemPosition();
                if (anchorPosition >= 0) {
                    View firstView = layoutManager.findViewByPosition(anchorPosition);
                    anchorOffset = firstView == null
                            ? 0 : firstView.getTop() - binding.rvMessages.getPaddingTop();
                }
            }
        }
        messageAdapter.submitList(completed);
        if (prepend && layoutManager != null && anchorPosition >= 0) {
            LinearLayoutManager manager = layoutManager;
            int target = anchorPosition + added;
            int offset = anchorOffset;
            binding.rvMessages.post(() ->
                    manager.scrollToPositionWithOffset(target, offset));
        } else if (!completed.isEmpty() && (added != 0 || lastCompleted.isEmpty()
                || !sameMessage(lastCompleted.get(lastCompleted.size() - 1),
                        completed.get(completed.size() - 1)))) {
            int last = completed.size() - 1;
            binding.rvMessages.post(() -> binding.rvMessages.scrollToPosition(last));
        }
        lastCompleted = new ArrayList<>(completed);
    }

    /** 顶部“加载更早消息”按钮：加载中显示进度文案，失败可点击重试；生成中隐藏。 */
    private void renderOlderBar(ChatUiState state) {
        if (state == null || state.isBusy() || !(state.hasOlder() || state.isLoadingOlder()
                || (state.getOlderError() != null && !state.getOlderError().isEmpty()))) {
            binding.btnLoadOlder.setVisibility(View.GONE);
            return;
        }
        binding.btnLoadOlder.setVisibility(View.VISIBLE);
        if (state.isLoadingOlder()) {
            binding.btnLoadOlder.setText(R.string.load_older_loading);
            binding.btnLoadOlder.setEnabled(false);
        } else if (state.getOlderError() != null && !state.getOlderError().isEmpty()) {
            binding.btnLoadOlder.setText(getString(R.string.load_older_failed_retry,
                    state.getOlderError()));
            binding.btnLoadOlder.setEnabled(true);
        } else {
            binding.btnLoadOlder.setText(R.string.load_older_action);
            binding.btnLoadOlder.setEnabled(true);
        }
    }

    /** 滚到列表顶部时自动上拉一页；失败后不自动重试，等用户点顶部按钮。 */
    private void maybeLoadOlder() {
        if (chatViewModel == null) {
            return;
        }
        ChatUiState state = chatViewModel.getState().getValue();
        if (state == null || state.isBusy() || !state.hasOlder() || state.isLoadingOlder()) {
            return;
        }
        if (state.getOlderError() != null && !state.getOlderError().isEmpty()) {
            return;
        }
        if (!binding.rvMessages.canScrollVertically(-1)) {
            chatViewModel.loadOlderHistory();
        }
    }

    private static boolean sameMessage(ChatMessage a, ChatMessage b) {
        return a != null && b != null
                && a.getRole() == b.getRole()
                && a.getContent().equals(b.getContent());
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
        boolean needSession = connectionState == ConnectionState.NEED_SESSION;
        binding.etInput.setEnabled(!needSession);
        binding.btnSend.setEnabled(canSend && hasText && !needSession);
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
        boolean needSession = connectionState == ConnectionState.NEED_SESSION;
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
        binding.connectionActions.setVisibility(canRetry || needSession ? View.VISIBLE : View.GONE);
        binding.btnRetry.setVisibility(canRetry ? View.VISIBLE : View.GONE);
        binding.btnConnectionSettings.setText(needSession
                ? R.string.empty_action_open_sessions
                : R.string.connection_open_settings);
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
            case NEED_SESSION:
                return getString(R.string.chat_status_need_session);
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
            case NEED_SESSION:
                return getString(R.string.empty_title_need_session);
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
        if (!isAMode()) {
            binding.tvDrawerMode.setText(getString(R.string.b_host_mode,
                hostStore.getActiveProfileLabel()));
            return;
        }
        binding.tvDrawerMode.setText(apiKeyStore.hasApiKey()
                ? R.string.api_key_is_set
                : R.string.api_key_not_set);
    }

    /** A 模式：Host 没有启用/凭据。注意 NEED_SESSION 仍是 B 模式。 */
    private boolean isAMode() {
        return !(hostStore.isEnabled() && hostStore.hasCredentials());
    }

    private String sessionLabel() {
        if (isAMode()) {
            String title = chatViewModel == null
                    ? "" : chatViewModel.getCurrentConversationTitle();
            return TextUtils.isEmpty(title) ? getString(R.string.chat_title) : title;
        }
        String title = hostStore.getSessionTitle();
        return TextUtils.isEmpty(title) ? hostStore.getSessionId() : title;
    }

    private void openSessionsDrawer() {
        binding.drawerRoot.openDrawer(binding.drawerPanel);
    }

    /**
     * 刷新抽屉会话列表：A 模式读本地会话，B 模式后台请求 Host 的 session/list。
     * B 模式同一时刻只允许一个列表请求，避免连点“点击重试”造成并发刷新。
     */
    private void refreshSessions() {
        if (isAMode()) {
            refreshLocalSessions();
            return;
        }
        if (!loadingSessions.compareAndSet(false, true)) {
            return;
        }
        binding.tvDrawerEmpty.setText(R.string.drawer_sessions_loading);
        binding.tvDrawerEmpty.setVisibility(View.VISIBLE);
        String host = hostStore.getHost();
        String token = hostStore.getToken();
        String cookie = hostStore.getCookie();
        new Thread(() -> {
            DshHostClient client = createHostClient(host, token, cookie);
            try {
                List<DshSessionSummary> sessions = client.listSessions();
                runOnUiThread(() -> {
                    loadingSessions.set(false);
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
                    loadingSessions.set(false);
                    binding.tvDrawerEmpty.setText(getString(R.string.b_host_load_failed_retry,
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

    /**
     * 点击抽屉里的会话。
     * - 同会话：空闲时重建连接并刷新历史（断网恢复入口）；生成中只关抽屉，避免重建时取消正在跑的 turn。
     * - 不同会话：保存选择并重建页面，由新的 ViewModel 拉取目标会话历史。
     */
    private void onSessionSelected(DshSessionSummary session) {
        String sessionId = session.getSessionId();
        if (TextUtils.equals(sessionId, hostStore.getSessionId())) {
            ChatUiState state = chatViewModel.getState().getValue();
            boolean busy = state != null && state.isBusy();
            binding.drawerRoot.closeDrawer(binding.drawerPanel);
            if (!busy) {
                resetChatState();
                recreate();
            }
            return;
        }
        String title = session.getTitle().isEmpty() ? sessionId : session.getTitle();
        if (TextUtils.isEmpty(hostStore.getCookie())) {
            hostStore.save(hostStore.getHost(), hostStore.getToken(), sessionId, title);
        } else {
            hostStore.saveCookie(hostStore.getHost(), hostStore.getCookie(), sessionId, title);
        }
        binding.drawerRoot.closeDrawer(binding.drawerPanel);
        resetChatState();
        recreate();
    }

    // ---- A 模式本地会话抽屉 ----

    private void applyDrawerForMode() {
        if (isAMode()) {
            binding.rvSessions.setAdapter(conversationAdapter);
            binding.btnDrawerNew.setVisibility(View.VISIBLE);
        } else {
            binding.rvSessions.setAdapter(drawerSessionAdapter);
            binding.btnDrawerNew.setVisibility(View.GONE);
        }
    }

    private void refreshLocalSessions() {
        binding.tvDrawerEmpty.setText(R.string.drawer_sessions_loading);
        binding.tvDrawerEmpty.setVisibility(View.VISIBLE);
        chatViewModel.refreshConversations();
    }

    private void renderConversationList(List<ConversationSummary> summaries) {
        if (conversationAdapter == null || chatViewModel == null || !isAMode()) {
            return;
        }
        conversationAdapter.submitList(summaries, chatViewModel.getCurrentConversationId());
        if (summaries == null || summaries.isEmpty()) {
            binding.tvDrawerEmpty.setText(R.string.drawer_no_sessions);
            binding.tvDrawerEmpty.setVisibility(View.VISIBLE);
        } else {
            binding.tvDrawerEmpty.setVisibility(View.GONE);
        }
    }

    private void startNewConversation() {
        chatViewModel.newConversation();
        binding.drawerRoot.closeDrawer(binding.drawerPanel);
        binding.toolbar.setTitle(sessionLabel());
        updateSendEnabled();
    }

    private void onConversationSelected(ConversationSummary conversation) {
        if (TextUtils.equals(conversation.getId(),
                chatViewModel.getCurrentConversationId())) {
            binding.drawerRoot.closeDrawer(binding.drawerPanel);
            return;
        }
        chatViewModel.openConversation(conversation.getId());
        binding.drawerRoot.closeDrawer(binding.drawerPanel);
    }

    private void onConversationMenu(ConversationSummary conversation) {
        String title = conversation.getTitle().isEmpty()
                ? getString(R.string.conversation_untitled)
                : conversation.getTitle();
        new MaterialAlertDialogBuilder(this)
                .setTitle(title)
                .setItems(new String[]{
                        getString(R.string.conversation_rename),
                        getString(R.string.conversation_delete)},
                        (dialog, which) -> {
                            if (which == 0) {
                                showRenameDialog(conversation);
                            } else {
                                confirmDeleteConversation(conversation);
                            }
                        })
                .setNegativeButton(R.string.b_cancel, null)
                .show();
    }

    private void showRenameDialog(ConversationSummary conversation) {
        EditText input = new EditText(this);
        input.setSingleLine(true);
        input.setHint(R.string.conversation_rename_hint);
        input.setText(conversation.getTitle());
        input.setSelection(input.getText().length());
        int padding = (int) (16 * getResources().getDisplayMetrics().density);
        input.setPadding(padding, padding, padding, padding);
        new MaterialAlertDialogBuilder(this)
                .setTitle(R.string.conversation_rename)
                .setView(input)
                .setPositiveButton(R.string.api_key_save, (dialog, which) ->
                        chatViewModel.renameConversation(
                                conversation.getId(), input.getText().toString()))
                .setNegativeButton(R.string.b_cancel, null)
                .show();
    }

    private void confirmDeleteConversation(ConversationSummary conversation) {
        String title = conversation.getTitle().isEmpty()
                ? getString(R.string.conversation_untitled)
                : conversation.getTitle();
        new MaterialAlertDialogBuilder(this)
                .setTitle(R.string.conversation_delete)
                .setMessage(getString(R.string.conversation_delete_message, title))
                .setPositiveButton(R.string.conversation_delete, (dialog, which) ->
                        chatViewModel.deleteConversation(conversation.getId()))
                .setNegativeButton(R.string.b_cancel, null)
                .show();
    }
}
