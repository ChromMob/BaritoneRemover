package me.chrommob.baritoneremover.webhook;

import me.chrommob.baritoneremover.BaritoneRemover;
import me.chrommob.baritoneremover.config.ConfigManager;

import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Queue;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentLinkedQueue;

public class Sender {
    private static final int CONNECT_TIMEOUT_MS = 5000;
    private static final int READ_TIMEOUT_MS = 5000;
    private static final int MAX_QUEUE_SIZE = 1000;

    private final ConfigManager configManager;
    private volatile String url;
    private volatile boolean enabled;
    private volatile int taskID = -1;

    private volatile int remaining = -1;
    private volatile long remainingReset = 0L;
    private final Queue<WebHookMessage> priorityMessages = new ConcurrentLinkedQueue<>();
    private final Queue<WebHookMessage> messages = new ConcurrentLinkedQueue<>();
    private final Map<String, Long> playerLastMessage = new ConcurrentHashMap<>();

    public Sender(ConfigManager configManager) {
        this.configManager = configManager;
    }

    public synchronized void load() {
        url = configManager.webHookUrl();
        enabled = configManager.webHookEnabled();
        if (taskID != -1 && BaritoneRemover.scheduler() != null) {
            BaritoneRemover.scheduler().cancel(taskID);
            taskID = -1;
        }
        if (enabled && url != null && !url.trim().isEmpty() && BaritoneRemover.scheduler() != null) {
            taskID = BaritoneRemover.scheduler().runTimer(this::sendMessages, 20L, 20L);
        }
    }

    public synchronized void shutdown() {
        enabled = false;
        if (taskID != -1 && BaritoneRemover.scheduler() != null) {
            BaritoneRemover.scheduler().cancel(taskID);
            taskID = -1;
        }
        priorityMessages.clear();
        messages.clear();
        playerLastMessage.clear();
    }

    public void add(String message, String username, boolean priority) {
        if (!enabled || message == null || url == null || url.trim().isEmpty()) {
            return;
        }
        String safeUser = username == null ? "unknown" : username;
        Queue<WebHookMessage> targetQueue = priority ? priorityMessages : messages;
        while (targetQueue.size() >= MAX_QUEUE_SIZE) {
            targetQueue.poll();
        }
        targetQueue.offer(new WebHookMessage(message, safeUser));
    }

    private void send(WebHookMessage message) {
        playerLastMessage.put(message.username, System.currentTimeMillis());
        HttpURLConnection connection = null;
        try {
            connection = (HttpURLConnection) new URL(url).openConnection();
            connection.setConnectTimeout(CONNECT_TIMEOUT_MS);
            connection.setReadTimeout(READ_TIMEOUT_MS);
            connection.setRequestMethod("POST");
            connection.setRequestProperty("Content-Type", "application/json; charset=UTF-8");
            connection.setRequestProperty("Accept", "application/json, text/plain, */*");
            connection.setRequestProperty("User-Agent", "BaritoneRemover");
            connection.setDoInput(true);
            connection.setDoOutput(true);

            byte[] payload = buildJsonPayload(message.content).getBytes(StandardCharsets.UTF_8);
            try (OutputStream out = connection.getOutputStream()) {
                out.write(payload);
                out.flush();
            }

            int status = connection.getResponseCode();
            InputStream stream = status >= 400 ? connection.getErrorStream() : connection.getInputStream();
            if (stream != null) {
                try (InputStream in = stream) {
                    byte[] buf = new byte[256];
                    while (in.read(buf) != -1) {
                        // Drain response body
                    }
                }
            }

            Map<String, List<String>> headers = connection.getHeaderFields();
            if (headers != null) {
                List<String> remHeaders = headers.get("X-RateLimit-Remaining");
                if (remHeaders != null && !remHeaders.isEmpty()) {
                    remaining = parseIntSafe(remHeaders.get(0), -1);
                } else {
                    remaining = -1;
                }
                List<String> resetHeaders = headers.get("X-RateLimit-Reset");
                if (resetHeaders != null && !resetHeaders.isEmpty()) {
                    remainingReset = parseLongSafe(resetHeaders.get(0), System.currentTimeMillis() / 1000L) * 1000L;
                } else {
                    remainingReset = System.currentTimeMillis();
                }
            }
        } catch (IOException e) {
            e.printStackTrace();
        } catch (Exception e) {
            e.printStackTrace();
        } finally {
            if (connection != null) {
                connection.disconnect();
            }
        }
    }

    private void sendMessages() {
        if (!enabled) {
            return;
        }
        while (!isRateLimited()) {
            WebHookMessage priorityMsg = priorityMessages.poll();
            if (priorityMsg == null) {
                break;
            }
            send(priorityMsg);
        }

        if (isRateLimited()) {
            return;
        }

        List<WebHookMessage> drained = new ArrayList<>();
        WebHookMessage queued;
        while ((queued = messages.poll()) != null) {
            drained.add(queued);
        }
        if (drained.isEmpty()) {
            return;
        }

        List<WebHookMessage> toSend = new ArrayList<>(drained.size());
        List<WebHookMessage> seenUsers = new ArrayList<>();
        for (WebHookMessage message : drained) {
            if (!playerLastMessage.containsKey(message.username)) {
                toSend.add(message);
            } else {
                seenUsers.add(message);
            }
        }
        seenUsers.sort(Comparator.comparingLong(o -> playerLastMessage.getOrDefault(o.username, 0L)));
        toSend.addAll(seenUsers);

        for (int i = 0; i < toSend.size(); i++) {
            if (isRateLimited()) {
                for (int j = i; j < toSend.size(); j++) {
                    messages.offer(toSend.get(j));
                }
                return;
            }
            send(toSend.get(i));
        }
    }

    private boolean isRateLimited() {
        return remaining == 0 && remainingReset > System.currentTimeMillis();
    }

    public static String buildJsonPayload(String content) {
        return "{\"content\":\"" + escapeJson(content) + "\"}";
    }

    public static String escapeJson(String value) {
        if (value == null) {
            return "";
        }
        StringBuilder sb = new StringBuilder(value.length() + 16);
        for (int i = 0; i < value.length(); i++) {
            char c = value.charAt(i);
            switch (c) {
                case '\\':
                    sb.append("\\\\");
                    break;
                case '"':
                    sb.append("\\\"");
                    break;
                case '\b':
                    sb.append("\\b");
                    break;
                case '\f':
                    sb.append("\\f");
                    break;
                case '\n':
                    sb.append("\\n");
                    break;
                case '\r':
                    sb.append("\\r");
                    break;
                case '\t':
                    sb.append("\\t");
                    break;
                default:
                    if (c < 0x20) {
                        String hex = Integer.toHexString(c);
                        sb.append("\\u");
                        for (int k = hex.length(); k < 4; k++) {
                            sb.append('0');
                        }
                        sb.append(hex);
                    } else {
                        sb.append(c);
                    }
                    break;
            }
        }
        return sb.toString();
    }

    private static int parseIntSafe(String val, int fallback) {
        try {
            return Integer.parseInt(val.trim());
        } catch (NumberFormatException e) {
            return fallback;
        }
    }

    private static long parseLongSafe(String val, long fallback) {
        try {
            return Long.parseLong(val.trim());
        } catch (NumberFormatException e) {
            return fallback;
        }
    }
}

class WebHookMessage {
    public final String content;
    public final String username;
    public final long timestamp = System.currentTimeMillis();

    public WebHookMessage(String content, String username) {
        this.content = content;
        this.username = username;
    }

    @Override
    public boolean equals(Object obj) {
        if (!(obj instanceof WebHookMessage))
            return false;
        WebHookMessage message = (WebHookMessage) obj;
        return message.content.equals(content) && message.username.equals(username);
    }

    @Override
    public int hashCode() {
        return Objects.hash(content, username);
    }
}
