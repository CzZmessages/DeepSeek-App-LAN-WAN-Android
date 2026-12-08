package com.czz.dsh_app.net;

import android.net.Uri;

import java.io.IOException;
import java.util.concurrent.TimeUnit;
import java.util.regex.Pattern;

import okhttp3.MediaType;
import okhttp3.OkHttpClient;
import okhttp3.Request;
import okhttp3.RequestBody;
import okhttp3.Response;

/**
 * 兑换 DSH 远程登录二维码。
 *
 * <p>二维码内容是 {@code http://<authority>/?login=qr#<43位 base64url>}：一次性、约 2 分钟有效。
 * 兑换请求为 {@code POST <origin>/?login=qr}，{@code Content-Type: text/plain}，body 即那 43 位，
 * {@code Origin} 必须等于二维码自己的 origin；成功返回 {@code 204} + {@code Set-Cookie}。
 * 该 Cookie 与 authority 绑定，只能发给二维码里的同一个 host:port。</p>
 */
public final class QrLogin {

    private static final Pattern SECRET = Pattern.compile("^[A-Za-z0-9_-]{43}$");
    private static final MediaType TEXT = MediaType.get("text/plain; charset=utf-8");

    private QrLogin() {
    }

    /** 一张已兑换的登录票据：origin 与浏览器会话 Cookie。 */
    public static final class Ticket {
        public final String origin;
        public final String cookie;

        Ticket(String origin, String cookie) {
            this.origin = origin;
            this.cookie = cookie;
        }
    }

    public static Ticket exchange(String qrText) throws IOException {
        Uri uri = Uri.parse(qrText == null ? "" : qrText.trim());
        String scheme = uri.getScheme();
        if (!"http".equalsIgnoreCase(scheme) && !"https".equalsIgnoreCase(scheme)) {
            throw new IOException("不是 DSH 登录地址");
        }
        if (!"qr".equals(uri.getQueryParameter("login"))) {
            throw new IOException("不是 DSH 扫码登录链接");
        }
        String host = uri.getHost();
        if (host == null || host.isEmpty()) {
            throw new IOException("链接缺少 Host");
        }
        String secret = uri.getFragment();
        if (secret == null || !SECRET.matcher(secret).matches()) {
            throw new IOException("二维码内容不完整");
        }
        String origin = scheme + "://" + uri.getAuthority();
        String path = uri.getPath();
        String basePath = (path == null || path.isEmpty()) ? "/" : path;
        String url = origin + basePath + "?login=qr";

        OkHttpClient http = new OkHttpClient.Builder()
                .followRedirects(false)
                .connectTimeout(10, TimeUnit.SECONDS)
                .readTimeout(15, TimeUnit.SECONDS)
                .writeTimeout(15, TimeUnit.SECONDS)
                .build();
        Request request = new Request.Builder()
                .url(url)
                .header("Origin", origin)
                .post(RequestBody.create(secret, TEXT))
                .build();
        try (Response response = http.newCall(request).execute()) {
            if (response.code() == 403) {
                throw new IOException("二维码无效或已过期，请在 PC 上重新生成");
            }
            if (response.code() != 204) {
                throw new IOException("兑换失败：HTTP " + response.code());
            }
            String setCookie = response.header("Set-Cookie");
            if (setCookie == null || setCookie.isEmpty()) {
                throw new IOException("服务器没有返回登录 Cookie");
            }
            String cookie = setCookie.split(";", 2)[0].trim();
            if (!cookie.contains("=")) {
                throw new IOException("登录 Cookie 格式异常");
            }
            return new Ticket(origin, cookie);
        }
    }
}
