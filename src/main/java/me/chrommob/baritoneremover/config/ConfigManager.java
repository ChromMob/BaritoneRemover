package me.chrommob.baritoneremover.config;

import me.chrommob.baritoneremover.BaritoneRemover;
import me.chrommob.baritoneremover.checks.inter.Check;
import me.chrommob.baritoneremover.checks.inter.CheckData;
import me.chrommob.baritoneremover.checks.inter.Checks;
import me.chrommob.baritoneremover.webhook.Sender;
import net.kyori.adventure.platform.bukkit.BukkitAudiences;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import net.kyori.adventure.text.minimessage.MiniMessage;
import org.geysermc.floodgate.api.FloodgateApi;
import org.yaml.snakeyaml.DumperOptions;
import org.yaml.snakeyaml.Yaml;

import java.io.BufferedWriter;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStreamReader;
import java.io.OutputStreamWriter;
import java.nio.charset.StandardCharsets;
import java.time.LocalDate;
import java.time.LocalTime;
import java.time.format.DateTimeFormatter;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.BlockingQueue;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.TimeUnit;

public class ConfigManager {
    private static final ConfigData DEFAULT_CONFIG_DATA = new ConfigData(true, false, 20, "kick %player%");
    private static final DateTimeFormatter DATE_PREFIX_FORMATTER = DateTimeFormatter.ofPattern("yyyy-MM-dd-");
    private static final DateTimeFormatter TIME_FORMATTER = DateTimeFormatter.ofPattern("HH:mm:ss");
    private static final int DEBUG_QUEUE_CAPACITY = 8192;

    private final BaritoneRemover plugin;
    private final File configFile;
    private final File debugFolder;
    private File debugFile;
    private BufferedWriter debugWriter;
    private String currentDebugDatePrefix;
    private final Yaml yaml;
    private static volatile ConfigManager instance;
    private final Checks checks;
    private final Sender sender = new Sender(this);
    private final Map<Class<? extends Check>, ConfigData> configDataMap = new ConcurrentHashMap<>();
    private volatile Component prefix;
    private volatile Component punishmentMessage;
    private volatile double minTps = 18.0;
    private volatile boolean tempDebugLog = false;
    private volatile boolean logDebugToFile = false;
    private volatile boolean webHookEnabled;
    private volatile String webHookUrl;
    private volatile boolean pingDisableEnabled;
    private volatile int pingDisableThreshold;
    private LinkedHashMap<String, Object> config;
    private volatile BukkitAudiences adventure;
    private volatile boolean closed = false;
    private FloodgateApi floodgateApi;
    private final MiniMessage miniMessage = MiniMessage.miniMessage();

    private final BlockingQueue<String> debugQueue = new LinkedBlockingQueue<>(DEBUG_QUEUE_CAPACITY);
    private final Thread debugWriterThread;

    public BukkitAudiences adventure() {
        if (this.adventure == null || this.closed) {
            throw new IllegalStateException("Tried to access Adventure when the plugin was disabled!");
        }
        return this.adventure;
    }

    public boolean isAdventureAvailable() {
        return this.adventure != null && !this.closed;
    }

    public ConfigManager(BaritoneRemover pl) {
        this(pl, pl.configFile(), pl.debugFolder(), pl.checks(), true);
    }

    public ConfigManager(File configFile, File debugFolder, Checks checks) {
        this(null, configFile, debugFolder, checks, false);
    }

    private ConfigManager(BaritoneRemover pl, File configFile, File debugFolder, Checks checks, boolean createAdventure) {
        this.plugin = pl;
        this.configFile = configFile;
        this.debugFolder = debugFolder;
        this.checks = checks;
        instance = this;
        try {
            Class.forName("org.geysermc.floodgate.api.FloodgateApi");
            floodgateApi = FloodgateApi.getInstance();
        } catch (ClassNotFoundException ignored) {
        }
        if (createAdventure && pl != null) {
            this.adventure = BukkitAudiences.create(pl);
        }
        DumperOptions dumperOptions = new DumperOptions();
        dumperOptions.setDefaultFlowStyle(DumperOptions.FlowStyle.BLOCK);
        dumperOptions.setIndent(2);
        dumperOptions.setPrettyFlow(true);
        yaml = new Yaml(dumperOptions);

        this.debugWriterThread = new Thread(this::runDebugWriterLoop, "BaritoneRemover-DebugWriter");
        this.debugWriterThread.setDaemon(true);
        this.debugWriterThread.start();

        loadConfig();
        appendDebug("BaritoneRemover successfully loaded!");
    }

    private void runDebugWriterLoop() {
        try {
            while (!closed || !debugQueue.isEmpty()) {
                String line = closed ? debugQueue.poll() : debugQueue.poll(500L, TimeUnit.MILLISECONDS);
                if (line == null) {
                    continue;
                }
                writeLine(line);
                String next;
                while ((next = debugQueue.poll()) != null) {
                    writeLine(next);
                }
                flushWriter();
            }
        } catch (InterruptedException ignored) {
            String remaining;
            while ((remaining = debugQueue.poll()) != null) {
                writeLine(remaining);
            }
            flushWriter();
        } finally {
            closeWriter();
        }
    }

    private void ensureDebugWriter(String formattedDate) {
        if (debugWriter != null && formattedDate.equals(currentDebugDatePrefix)) {
            return;
        }
        closeWriter();
        File targetDebugFolder = plugin != null ? plugin.debugFolder() : debugFolder;
        if (targetDebugFolder == null) {
            return;
        }
        if (!targetDebugFolder.exists()) {
            targetDebugFolder.mkdirs();
        }
        int index = 1;
        File candidate = new File(targetDebugFolder, formattedDate + index + ".log");
        while (candidate.exists()) {
            index++;
            candidate = new File(targetDebugFolder, formattedDate + index + ".log");
        }
        debugFile = candidate;
        currentDebugDatePrefix = formattedDate;
        try {
            candidate.createNewFile();
            if (tempDebugLog) {
                candidate.deleteOnExit();
            }
            debugWriter = new BufferedWriter(
                    new OutputStreamWriter(new FileOutputStream(candidate, true), StandardCharsets.UTF_8));
        } catch (IOException e) {
            e.printStackTrace();
        }
    }

    private void writeLine(String line) {
        String datePrefix = LocalDate.now().format(DATE_PREFIX_FORMATTER);
        ensureDebugWriter(datePrefix);
        if (debugWriter == null) {
            return;
        }
        try {
            debugWriter.write(line);
            debugWriter.newLine();
        } catch (IOException e) {
            e.printStackTrace();
        }
    }

    private void flushWriter() {
        if (debugWriter != null) {
            try {
                debugWriter.flush();
            } catch (IOException e) {
                e.printStackTrace();
            }
        }
    }

    private void closeWriter() {
        if (debugWriter != null) {
            try {
                debugWriter.flush();
            } catch (IOException ignored) {
            }
            try {
                debugWriter.close();
            } catch (IOException ignored) {
            }
            debugWriter = null;
        }
    }

    public synchronized void loadConfig() {
        propagateDefault();
        if (configFile != null && configFile.exists()) {
            try (InputStreamReader reader = new InputStreamReader(new FileInputStream(configFile), StandardCharsets.UTF_8)) {
                Object loaded = yaml.load(reader);
                if (loaded instanceof LinkedHashMap) {
                    config = merge((LinkedHashMap<String, Object>) loaded, config);
                } else if (loaded instanceof Map) {
                    config = merge(new LinkedHashMap<>((Map<String, Object>) loaded), config);
                }
            } catch (IOException ignored) {
            }
        }
        if (checks != null && config.get("checks") instanceof Map) {
            Set<String> validCheckKeys = new HashSet<>();
            for (Class<? extends Check> check : checks.getChecks()) {
                CheckData checkData = check.getAnnotation(CheckData.class);
                if (checkData != null && !checkData.hidden()) {
                    validCheckKeys.add(checkData.name() + checkData.identifier());
                }
            }
            ((Map<?, ?>) config.get("checks")).keySet().retainAll(validCheckKeys);
        }
        saveConfig();

        minTps = parseDouble(config.get("min-tps"), 18.0);
        tempDebugLog = parseBoolean(config.get("temp-debug-log"), false);
        logDebugToFile = parseBoolean(config.get("log-debug-to-file"), false);
        if (tempDebugLog && debugFile != null) {
            debugFile.deleteOnExit();
        }

        Component defaultPrefix = Component.text("[").color(NamedTextColor.WHITE)
                .append(Component.text("BaritoneRemover").color(NamedTextColor.RED))
                .append(Component.text("] ").color(NamedTextColor.WHITE));
        Object prefixObj = config.get("prefix");
        prefix = prefixObj != null ? miniMessage.deserializeOr(prefixObj.toString(), defaultPrefix) : defaultPrefix;

        Object punishMsgObj = config.get("punishment-message");
        String punishMsgRaw = punishMsgObj != null
                ? punishMsgObj.toString()
                : "Player <red>{player}</red> has been flagged for <red>{check}</red> (VL: {vl}/{punish-vl})";
        punishmentMessage = miniMessage.deserialize(punishMsgRaw);

        Map<String, Object> webHook = asMap(config.get("webhook"));
        webHookEnabled = parseBoolean(webHook.get("enable"), false);
        Object hookUrlObj = webHook.get("url");
        webHookUrl = hookUrlObj != null ? hookUrlObj.toString() : "";

        Map<String, Object> pingDisable = asMap(config.get("ping-disable"));
        pingDisableEnabled = parseBoolean(pingDisable.get("enabled"), false);
        pingDisableThreshold = parseInt(pingDisable.get("threshold"), 200);

        Map<String, Object> configChecks = asMap(config.get("checks"));
        Map<String, Class<? extends Check>> byKey = new HashMap<>();
        if (checks != null) {
            for (Class<? extends Check> check : checks.getChecks()) {
                CheckData checkData = check.getAnnotation(CheckData.class);
                if (checkData == null) {
                    configDataMap.put(check, DEFAULT_CONFIG_DATA);
                    continue;
                }
                if (checkData.hidden()) {
                    configDataMap.put(check, new ConfigData(true, false, 20, "kick %player%"));
                    continue;
                }
                byKey.put(checkData.name() + checkData.identifier(), check);
            }
        }

        configChecks.forEach((key, value) -> {
            if (key == null || !(value instanceof Map)) {
                return;
            }
            Class<? extends Check> checkClass = byKey.get(key);
            if (checkClass == null) {
                return;
            }
            Map<String, Object> checkMap = (Map<String, Object>) value;
            boolean enable = parseBoolean(checkMap.get("enable"), true);
            boolean punish = parseBoolean(checkMap.get("punish"), true);
            int punishVl = Math.max(1, parseInt(checkMap.get("punish-vl"), 20));
            Object cmdObj = checkMap.get("punish-command");
            String punishCommand = cmdObj != null ? cmdObj.toString() : "kick %player%";
            configDataMap.put(checkClass, new ConfigData(enable, punish, punishVl, punishCommand));
        });
        sender.load();
    }

    @SuppressWarnings("unchecked")
    private LinkedHashMap<String, Object> merge(LinkedHashMap<String, Object> load,
            LinkedHashMap<String, Object> defaults) {
        if (load == null) {
            return defaults;
        }
        if (defaults == null) {
            return load;
        }
        defaults.forEach((key, value) -> {
            if (value instanceof LinkedHashMap) {
                Object existing = load.get(key);
                LinkedHashMap<String, Object> existingMap = existing instanceof LinkedHashMap
                        ? (LinkedHashMap<String, Object>) existing
                        : (existing instanceof Map ? new LinkedHashMap<>((Map<String, Object>) existing) : null);
                load.put(key, merge(existingMap, (LinkedHashMap<String, Object>) value));
            } else {
                if (!load.containsKey(key)) {
                    load.put(key, value);
                }
            }
        });
        LinkedHashMap<String, Object> newLoad = new LinkedHashMap<>();
        defaults.forEach((key, value) -> {
            if (load.containsKey(key)) {
                newLoad.put(key, load.get(key));
            }
        });
        load.forEach((key, value) -> {
            if (!defaults.containsKey(key)) {
                newLoad.put(key, value);
            } else if (value instanceof LinkedHashMap && defaults.get(key) instanceof LinkedHashMap) {
                newLoad.put(key,
                        merge((LinkedHashMap<String, Object>) value, (LinkedHashMap<String, Object>) defaults.get(key)));
            }
        });
        return newLoad;
    }

    private void propagateDefault() {
        config = new LinkedHashMap<>();

        config.put("prefix", "[<red>BaritoneRemover<white>] ");

        config.put("punishment-message", "Player <red>{player}</red> has been flagged for <red>{check}</red> (VL: {vl}/{punish-vl})");

        config.put("min-tps", 18.0);

        config.put("temp-debug-log", false);

        config.put("log-debug-to-file", false);

        Map<String, Object> pingDisable = new LinkedHashMap<>();
        pingDisable.put("enabled", false);
        pingDisable.put("threshold", 200);
        config.put("ping-disable", pingDisable);

        Map<String, Object> webHook = new LinkedHashMap<>();
        webHook.put("enable", false);
        webHook.put("url", "https://discord.com/api/webhooks/1234567890/abcdefghijklmnopqrstuvwxyz");
        config.put("webhook", webHook);

        Map<String, Object> configChecks = new LinkedHashMap<>();
        if (checks != null) {
            checks.getChecks().forEach(check -> {
                CheckData checkData = check.getAnnotation(CheckData.class);
                if (checkData == null) {
                    configDataMap.put(check, DEFAULT_CONFIG_DATA);
                    return;
                }
                if (checkData.hidden()) {
                    configDataMap.put(check, new ConfigData(true, false, 20, "kick %player%"));
                    return;
                }
                LinkedHashMap<String, Object> checkMap = new LinkedHashMap<>();
                checkMap.put("enable", true);
                checkMap.put("punish", true);
                checkMap.put("punish-vl", 20);
                checkMap.put("punish-command", "kick %player%");
                configChecks.put(checkData.name() + checkData.identifier(), checkMap);
                configDataMap.put(check, new ConfigData(true, true, 20, "kick %player%"));
            });
        }

        config.put("checks", configChecks);
    }

    public void saveConfig() {
        if (configFile == null) {
            return;
        }
        String configString = yaml.dump(config);
        File parent = configFile.getParentFile();
        if (parent != null && !parent.exists()) {
            parent.mkdirs();
        }
        try (OutputStreamWriter writer = new OutputStreamWriter(new FileOutputStream(configFile), StandardCharsets.UTF_8)) {
            writer.write(configString);
        } catch (IOException e) {
            e.printStackTrace();
        }
    }

    public void appendDebug(String message) {
        if (closed || message == null) {
            return;
        }
        String formattedTime = LocalTime.now().format(TIME_FORMATTER);
        debugQueue.offer("[" + formattedTime + "] " + message);
    }

    public void shutdown() {
        sender.shutdown();
        closed = true;
        if (debugWriterThread != null) {
            debugWriterThread.interrupt();
            try {
                debugWriterThread.join(2000L);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            }
        }
        closeWriter();
        if (adventure != null) {
            try {
                adventure.close();
            } catch (Exception ignored) {
            }
        }
        if (instance == this) {
            instance = null;
        }
    }

    public ConfigData getConfigData(Class<? extends Check> check) {
        return configDataMap.getOrDefault(check, DEFAULT_CONFIG_DATA);
    }

    public Component prefix() {
        return prefix;
    }

    public Component punishmentMessage() {
        return punishmentMessage;
    }

    public static ConfigManager getInstance() {
        return instance;
    }

    public FloodgateApi floodgateApi() {
        return floodgateApi;
    }

    public boolean webHookEnabled() {
        return webHookEnabled;
    }

    public String webHookUrl() {
        return webHookUrl;
    }

    public boolean pingDisableEnabled() {
        return pingDisableEnabled;
    }

    public int pingDisableThreshold() {
        return pingDisableThreshold;
    }

    public boolean logDebugToFile() {
        return logDebugToFile;
    }

    public Sender sender() {
        return sender;
    }

    public double minTps() {
        return minTps;
    }

    public BaritoneRemover plugin() {
        return plugin;
    }

    @SuppressWarnings("unchecked")
    private static Map<String, Object> asMap(Object value) {
        if (value instanceof Map) {
            return (Map<String, Object>) value;
        }
        return new LinkedHashMap<>();
    }

    private static double parseDouble(Object value, double fallback) {
        if (value instanceof Number) {
            return ((Number) value).doubleValue();
        }
        if (value == null) {
            return fallback;
        }
        try {
            return Double.parseDouble(value.toString().trim());
        } catch (NumberFormatException e) {
            return fallback;
        }
    }

    private static int parseInt(Object value, int fallback) {
        if (value instanceof Number) {
            return ((Number) value).intValue();
        }
        if (value == null) {
            return fallback;
        }
        String str = value.toString().trim();
        try {
            return Integer.parseInt(str);
        } catch (NumberFormatException e) {
            try {
                return (int) Double.parseDouble(str);
            } catch (NumberFormatException e2) {
                return fallback;
            }
        }
    }

    private static boolean parseBoolean(Object value, boolean fallback) {
        if (value instanceof Boolean) {
            return (Boolean) value;
        }
        if (value == null) {
            return fallback;
        }
        return Boolean.parseBoolean(value.toString().trim());
    }
}
