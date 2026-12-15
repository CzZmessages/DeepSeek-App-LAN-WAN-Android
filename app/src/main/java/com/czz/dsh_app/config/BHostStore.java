package com.czz.dsh_app.config;

import android.content.Context;
import android.content.SharedPreferences;

import com.czz.dsh_app.model.BHostProfile;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

/**
 * B 模式的 Host 配置：多套 Host 档案存在应用私有 SQLite（dsh.db），
 * B/A 开关与当前档案 id 存在 meta 表。旧版 SharedPreferences 单份配置首次打开时迁移。
 *
 * <p>对外保留旧方法：读写都作用于“当前档案”，MainActivity 调用层基本不变。</p>
 */
public final class BHostStore {

    private static final String PREFS_NAME = "dsh_prefs";
    private static final String LEGACY_ENABLED = "b_enabled";
    private static final String LEGACY_HOST = "b_host";
    private static final String LEGACY_TOKEN = "b_token";
    private static final String LEGACY_COOKIE = "b_cookie";
    private static final String LEGACY_SESSION = "b_session";
    private static final String LEGACY_SESSION_TITLE = "b_session_title";
    private static final String DEFAULT_HOST = "http://127.0.0.1:3080/";

    private static final String META_B_MODE = "b_mode";
    private static final String META_ACTIVE_PROFILE = "active_profile_id";

    private final HostProfileDb db;
    private final SharedPreferences legacyPrefs;

    public BHostStore(Context context) {
        this(new HostProfileDb(context),
                context.getApplicationContext().getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE));
    }

    /** 测试用：注入独立的 DB 与旧版 SP。 */
    BHostStore(HostProfileDb db, SharedPreferences legacyPrefs) {
        this.db = db;
        this.legacyPrefs = legacyPrefs;
        migrateLegacyIfNeeded();
    }

    // ---- 元数据 / 旧接口（均作用于当前档案） ----

    public boolean isEnabled() {
        return "1".equals(db.getMeta(META_B_MODE));
    }

    public String getHost() {
        BHostProfile active = getActiveProfile();
        return active == null || active.getHost().isEmpty() ? DEFAULT_HOST : active.getHost();
    }

    public String getToken() {
        BHostProfile active = getActiveProfile();
        return active == null ? "" : active.getToken();
    }

    public String getCookie() {
        BHostProfile active = getActiveProfile();
        return active == null ? "" : active.getCookie();
    }

    public String getSessionId() {
        BHostProfile active = getActiveProfile();
        return active == null ? "" : active.getSessionId();
    }

    public String getSessionTitle() {
        BHostProfile active = getActiveProfile();
        return active == null ? "" : active.getSessionTitle();
    }

    /** 抽屉顶部显示的当前档案标识：名称留空时退回 Host。 */
    public String getActiveProfileLabel() {
        BHostProfile active = getActiveProfile();
        if (active == null) {
            return getHost();
        }
        String label = active.displayName();
        return label.isEmpty() ? getHost() : label;
    }

    public boolean isReady() {
        return isEnabled()
                && hasCredentials()
                && !getSessionId().isEmpty();
    }

    /** 是否已经有可用凭据（token 或 cookie），不代表已会话就绪。 */
    public boolean hasCredentials() {
        return !getToken().isEmpty() || !getCookie().isEmpty();
    }

    /** 切换当前生效模式：true=B Host，false=A 直连；不清除任何配置。 */
    public void setMode(boolean bMode) {
        db.putMeta(META_B_MODE, bMode ? "1" : "0");
    }

    // ---- 多档案管理 ----

    /** 所有档案：当前档案排第一，其余按最近更新排序。 */
    public List<BHostProfile> listProfiles() {
        List<BHostProfile> all = db.readAllProfiles();
        String activeId = getActiveProfileId();
        List<BHostProfile> ordered = new ArrayList<>(all.size());
        BHostProfile active = null;
        for (BHostProfile profile : all) {
            if (profile.getId().equals(activeId)) {
                active = profile;
            } else {
                ordered.add(profile);
            }
        }
        if (active != null) {
            ordered.add(0, active);
        }
        return ordered;
    }

    public String getActiveProfileId() {
        return db.getMeta(META_ACTIVE_PROFILE);
    }

    public BHostProfile getActiveProfile() {
        return db.findProfile(getActiveProfileId());
    }

    public BHostProfile getProfile(String id) {
        return db.findProfile(id);
    }

    /** 新增或覆盖档案；activate=true 时同时设为当前档案并打开 B 模式。 */
    public void upsertProfile(BHostProfile profile, boolean activate) {
        if (profile == null || profile.getId().isEmpty()) {
            return;
        }
        db.transaction(() -> {
            db.upsertProfile(profile);
            if (activate) {
                db.putMeta(META_ACTIVE_PROFILE, profile.getId());
                db.putMeta(META_B_MODE, "1");
            }
        });
    }

    /** 切换当前档案（并打开 B 模式），不动该档案的凭证与会话。 */
    public void setActiveProfile(String id) {
        if (id == null || id.isEmpty() || db.findProfile(id) == null) {
            return;
        }
        db.transaction(() -> {
            db.putMeta(META_ACTIVE_PROFILE, id);
            db.putMeta(META_B_MODE, "1");
        });
    }

    /**
     * 删除档案。若删的是当前档案：有剩余则切到最近更新的一个（保持 B 模式），
     * 没有剩余则清空当前档案并关闭 B 模式。
     */
    public void deleteProfile(String id) {
        if (id == null || id.isEmpty()) {
            return;
        }
        db.transaction(() -> {
            boolean wasActive = id.equals(db.getMeta(META_ACTIVE_PROFILE));
            db.deleteProfile(id);
            if (!wasActive) {
                return;
            }
            List<BHostProfile> remaining = db.readAllProfiles();
            if (remaining.isEmpty()) {
                db.putMeta(META_ACTIVE_PROFILE, "");
                db.putMeta(META_B_MODE, "0");
            } else {
                db.putMeta(META_ACTIVE_PROFILE, remaining.get(0).getId());
            }
        });
    }

    // ---- 兼容旧调用：更新当前档案（没有则新建） ----

    public void save(String host, String token, String sessionId, String sessionTitle) {
        saveCredentials(host, token, "", sessionId, sessionTitle);
    }

    public void saveCookie(String host, String cookie, String sessionId, String sessionTitle) {
        saveCredentials(host, "", cookie, sessionId, sessionTitle);
    }

    /** 清空所有档案与 B 开关；不影响同 SP 里的 A API Key。 */
    public void clear() {
        db.transaction(() -> {
            db.deleteAllProfiles();
            db.putMeta(META_ACTIVE_PROFILE, "");
            db.putMeta(META_B_MODE, "0");
        });
        removeLegacyKeys();
    }

    private void saveCredentials(String host, String token, String cookie,
                                 String sessionId, String sessionTitle) {
        db.transaction(() -> {
            BHostProfile current = getActiveProfile();
            String id = current == null ? UUID.randomUUID().toString() : current.getId();
            String name = current == null ? "" : current.getName();
            int sortOrder = current == null ? 0 : current.getSortOrder();
            BHostProfile updated = new BHostProfile(id, name, host, token, cookie,
                    sessionId, sessionTitle, sortOrder, System.currentTimeMillis());
            db.upsertProfile(updated);
            db.putMeta(META_ACTIVE_PROFILE, id);
            db.putMeta(META_B_MODE, "1");
        });
    }

    /** 旧版单份 SP 配置 → 一个档案；只迁移一次。 */
    private void migrateLegacyIfNeeded() {
        if (!db.readAllProfiles().isEmpty()) {
            removeLegacyKeys();
            return;
        }
        String host = legacyPrefs.getString(LEGACY_HOST, "");
        String token = legacyPrefs.getString(LEGACY_TOKEN, "");
        String cookie = legacyPrefs.getString(LEGACY_COOKIE, "");
        String sessionId = legacyPrefs.getString(LEGACY_SESSION, "");
        String sessionTitle = legacyPrefs.getString(LEGACY_SESSION_TITLE, "");
        boolean enabled = legacyPrefs.getBoolean(LEGACY_ENABLED, false);
        boolean hasLegacy = !host.isEmpty() || !token.isEmpty() || !cookie.isEmpty()
                || !sessionId.isEmpty() || !sessionTitle.isEmpty();
        if (!hasLegacy) {
            return;
        }
        String id = UUID.randomUUID().toString();
        BHostProfile profile = new BHostProfile(id, "", host, token, cookie,
                sessionId, sessionTitle, 0, System.currentTimeMillis());
        db.transaction(() -> {
            db.upsertProfile(profile);
            db.putMeta(META_ACTIVE_PROFILE, id);
            db.putMeta(META_B_MODE, enabled ? "1" : "0");
        });
        removeLegacyKeys();
    }

    private void removeLegacyKeys() {
        legacyPrefs.edit()
                .remove(LEGACY_ENABLED)
                .remove(LEGACY_HOST)
                .remove(LEGACY_TOKEN)
                .remove(LEGACY_COOKIE)
                .remove(LEGACY_SESSION)
                .remove(LEGACY_SESSION_TITLE)
                .apply();
    }
}
