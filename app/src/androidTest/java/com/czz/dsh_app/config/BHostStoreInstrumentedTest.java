package com.czz.dsh_app.config;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import android.content.Context;
import android.content.SharedPreferences;

import androidx.test.core.app.ApplicationProvider;
import androidx.test.ext.junit.runners.AndroidJUnit4;

import com.czz.dsh_app.model.BHostProfile;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;

import java.util.List;
import java.util.UUID;

/** 用独立库名/SP 名称跑真机 SQLite 测试，不碰正式 dsh.db 与 dsh_prefs。 */
@RunWith(AndroidJUnit4.class)
public class BHostStoreInstrumentedTest {

    private Context context;
    private String dbName;
    private SharedPreferences prefs;
    private HostProfileDb db;
    private BHostStore store;

    @Before
    public void setUp() {
        context = ApplicationProvider.getApplicationContext();
        String suffix = UUID.randomUUID().toString().replace("-", "");
        dbName = "dsh_test_" + suffix + ".db";
        prefs = context.getSharedPreferences("dsh_test_prefs_" + suffix, Context.MODE_PRIVATE);
        db = new HostProfileDb(context, dbName);
        store = new BHostStore(db, prefs);
    }

    @After
    public void tearDown() {
        db.close();
        context.deleteDatabase(dbName);
        prefs.edit().clear().apply();
    }

    @Test
    public void migratesLegacyPrefsIntoOneProfile() {
        prefs.edit()
                .putBoolean("b_enabled", true)
                .putString("b_host", "http://192.168.1.110:3080/")
                .putString("b_token", "tok")
                .putString("b_cookie", "ck")
                .putString("b_session", "s1")
                .putString("b_session_title", "旧会话")
                .apply();
        db.close();
        db = new HostProfileDb(context, dbName);
        store = new BHostStore(db, prefs);

        List<BHostProfile> profiles = store.listProfiles();
        assertEquals(1, profiles.size());
        BHostProfile profile = profiles.get(0);
        assertEquals(profile.getId(), store.getActiveProfileId());
        assertEquals("http://192.168.1.110:3080/", profile.getHost());
        assertEquals("tok", profile.getToken());
        assertEquals("ck", profile.getCookie());
        assertEquals("s1", profile.getSessionId());
        assertEquals("旧会话", profile.getSessionTitle());
        assertTrue(store.isEnabled());
        assertTrue(store.isReady());
        assertFalse(prefs.contains("b_host"));
        assertFalse(prefs.contains("b_cookie"));
    }

    @Test
    public void saveUpdatesActiveProfileAndSaveCookieSwitchesCredential() {
        store.save("http://a/", "tok", "s1", "标题");
        assertEquals(1, store.listProfiles().size());
        BHostProfile first = store.getActiveProfile();
        assertNotNull(first);
        assertEquals("tok", first.getToken());
        assertEquals("", first.getCookie());
        assertEquals("s1", first.getSessionId());
        assertEquals("http://a/", store.getActiveProfileLabel());
        assertTrue(store.isEnabled());

        store.saveCookie("http://a/", "ck", "s2", "标题2");
        assertEquals(1, store.listProfiles().size());
        BHostProfile second = store.getActiveProfile();
        assertEquals(first.getId(), second.getId());
        assertEquals("", second.getToken());
        assertEquals("ck", second.getCookie());
        assertEquals("s2", second.getSessionId());
        assertEquals("标题2", second.getSessionTitle());
        assertTrue(store.isReady());
    }

    @Test
    public void upsertAndSwitchProfilesKeepsSessionsAndCredentials() {
        BHostProfile p1 = new BHostProfile("p1", "主机一", "http://a/", "tok", "",
                "s1", "T1", 0, 10L);
        BHostProfile p2 = new BHostProfile("p2", "主机二", "http://b/", "", "ck",
                "s2", "T2", 0, 20L);
        store.upsertProfile(p1, true);
        store.upsertProfile(p2, false);
        assertEquals("p1", store.getActiveProfileId());

        store.setActiveProfile("p2");
        assertEquals("p2", store.getActiveProfileId());
        assertEquals("http://b/", store.getHost());
        assertEquals("ck", store.getCookie());
        assertEquals("s2", store.getSessionId());
        assertEquals("主机二", store.getActiveProfileLabel());
        assertTrue(store.isReady());

        List<BHostProfile> ordered = store.listProfiles();
        assertEquals(2, ordered.size());
        assertEquals("p2", ordered.get(0).getId());
        assertEquals("p1", ordered.get(1).getId());
    }

    @Test
    public void deletingActiveProfileFallsBackToRemainingProfile() {
        store.upsertProfile(new BHostProfile("p1", "一", "http://a/", "t1", "",
                "s1", "T1", 0, 1L), true);
        store.upsertProfile(new BHostProfile("p2", "二", "http://b/", "t2", "",
                "s2", "T2", 0, 2L), false);

        store.deleteProfile("p1");
        assertEquals("p2", store.getActiveProfileId());
        assertTrue(store.isEnabled());
        assertEquals("http://b/", store.getHost());
        assertEquals(1, store.listProfiles().size());
    }

    @Test
    public void deletingInactiveProfileKeepsActiveProfile() {
        store.upsertProfile(new BHostProfile("p1", "一", "http://a/", "t1", "",
                "", "", 0, 1L), true);
        store.upsertProfile(new BHostProfile("p2", "二", "http://b/", "t2", "",
                "", "", 0, 2L), false);

        store.deleteProfile("p2");
        assertEquals("p1", store.getActiveProfileId());
        assertEquals(1, store.listProfiles().size());
        assertTrue(store.isEnabled());
        assertNull(store.getProfile("p2"));
    }

    @Test
    public void deletingLastProfileDisablesB() {
        store.upsertProfile(new BHostProfile("p1", "一", "http://a/", "t1", "",
                "s1", "T1", 0, 1L), true);
        store.deleteProfile("p1");
        assertTrue(store.listProfiles().isEmpty());
        assertEquals("", store.getActiveProfileId());
        assertFalse(store.isEnabled());
        assertFalse(store.isReady());
        assertEquals("http://127.0.0.1:3080/", store.getHost());
    }

    @Test
    public void setModeFalseKeepsActiveProfileForSwitchBack() {
        store.upsertProfile(new BHostProfile("p1", "一", "http://a/", "t1", "",
                "s1", "T1", 0, 1L), true);
        store.setMode(false);
        assertFalse(store.isEnabled());
        assertNotNull(store.getActiveProfile());
        store.setMode(true);
        assertTrue(store.isReady());
    }

    @Test
    public void clearWipesProfilesAndMetaAndLegacyDoesNotRevive() {
        store.upsertProfile(new BHostProfile("p1", "一", "http://a/", "t1", "",
                "s1", "T1", 0, 1L), true);
        store.clear();
        assertTrue(store.listProfiles().isEmpty());
        assertFalse(store.isEnabled());
        BHostStore reopened = new BHostStore(db, prefs);
        assertTrue(reopened.listProfiles().isEmpty());
        assertFalse(reopened.isEnabled());
    }
}
