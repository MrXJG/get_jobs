package com.getjobs.worker.utils;

import com.getjobs.application.service.ConfigService;
import lombok.extern.slf4j.Slf4j;
import org.apache.hc.client5.http.fluent.Request;
import org.springframework.stereotype.Service;
import org.springframework.beans.factory.annotation.Autowired;

import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.Map;
import com.fasterxml.jackson.databind.ObjectMapper;

/**
 * @author loks666
 * 项目链接: <a href="https://github.com/loks666/get_jobs">https://github.com/loks666/get_jobs</a>
 */
@Slf4j
@Service
public class Bot {

    private static volatile Bot INSTANCE;

    private final ConfigService configService;
    private String hookUrl;
    private boolean isSend;

    @Autowired
    public Bot(ConfigService configService) {
        this.configService = configService;
        INSTANCE = this;
        reloadConfig();
    }

    /**
     * 从数据库配置表加载所需配置
     */
    public void reloadConfig() {
        try {
            this.hookUrl = configService.getConfigValue("HOOK_URL");
            String sendFlag = configService.getConfigValue("BOT_IS_SEND");
            this.isSend = ("true".equalsIgnoreCase(sendFlag) || "1".equals(sendFlag));

            if (this.hookUrl == null || this.hookUrl.isBlank()) {
                log.warn("HOOK_URL 未配置，Bot 将不发送消息。");
                this.isSend = false;
            }
        } catch (Exception e) {
            log.error("加载Bot配置失败: {}", e.getMessage());
            this.isSend = false;
        }
    }

    public static void sendMessageByTime(String message) {
        Bot inst = INSTANCE;
        if (inst == null) {
            log.error("Bot 尚未初始化为 Spring Bean，忽略发送。");
            return;
        }
        inst.sendMessageByTimeInstance(message);
    }

    public void sendMessageByTimeInstance(String message) {
        String currentTime = new SimpleDateFormat("yyyy-MM-dd HH:mm:ss").format(new Date());
        String formattedMessage = String.format("%s %s", currentTime, message);
        sendMessageInstance(formattedMessage);
    }

    public static void sendMessage(String message) {
        Bot inst = INSTANCE;
        if (inst == null) {
            log.warn("Bot 尚未初始化为 Spring Bean，忽略发送。");
            return;
        }
        inst.sendMessageInstance(message);
    }

    public void sendMessageInstance(String message) {
        String provider = configService.getConfigValue("BOT_PROVIDER");
        if ("bark".equals(provider)) {
            String enabled = configService.getConfigValue("BOT_IS_SEND");
            if ("1".equals(enabled) || "true".equalsIgnoreCase(enabled)) {
                try {
                    sendBark(message);
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                } catch (Exception e) {
                    log.warn("Bark push failed ({})", e.getClass().getSimpleName());
                }
            }
            return;
        }
        reloadConfig();
        if (!isSend) return;
        if (hookUrl == null || hookUrl.isBlank()) {
            log.warn("HOOK_URL 未设置，无法推送消息。");
            return;
        }
        try {
            String response = Request.post(hookUrl)
                    .bodyString("{\"msgtype\": \"text\", \"text\": {\"content\": \"" + message + "\"}}",
                            org.apache.hc.core5.http.ContentType.APPLICATION_JSON)
                    .execute()
                    .returnContent()
                    .asString();
            log.info("消息推送成功: {}", response);
        } catch (Exception e) {
            log.error("消息推送失败: {}", e.getMessage());
        }
    }

    public static void main(String[] args) {
        // 本地测试请确保 Spring 容器已初始化并注入 ConfigService。
    }

    private final ObjectMapper barkJson = new ObjectMapper();
    private final java.net.http.HttpClient barkHttp = java.net.http.HttpClient.newBuilder()
            .connectTimeout(java.time.Duration.ofSeconds(5)).build();

    public void sendBark(String message) throws Exception {
        var config = configService.getAllConfigsAsMap();
        var address = config.getOrDefault("BARK_SERVER_URL", "").strip();
        var key = config.getOrDefault("BARK_DEVICE_KEY", "").strip();
        var base = java.net.URI.create(address);
        if (!"https".equalsIgnoreCase(base.getScheme()) || base.getHost() == null || base.getRawUserInfo() != null
                || base.getRawQuery() != null || base.getRawFragment() != null || key.isEmpty()) {
            throw new IllegalArgumentException("Invalid Bark configuration");
        }
        var endpoint = java.net.URI.create(address.replaceAll("/+$", "") + "/push");
        var body = barkJson.writeValueAsString(Map.of("device_key", key, "title", "GetJobs", "body", message));
        var request = java.net.http.HttpRequest.newBuilder(endpoint)
                .timeout(java.time.Duration.ofSeconds(10)).header("Content-Type", "application/json")
                .POST(java.net.http.HttpRequest.BodyPublishers.ofString(body)).build();
        var response = barkHttp.send(request, java.net.http.HttpResponse.BodyHandlers.ofString());
        if (response.statusCode() != 200 || barkJson.readTree(response.body()).path("code").asInt() != 200) {
            throw new java.io.IOException("Bark rejected the notification");
        }
    }

}
