package com.baari.notification;

import java.time.Duration;
import java.util.Optional;
import java.util.UUID;
import java.util.regex.Pattern;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.SmartLifecycle;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Component;

/**
 * Receives what patients send to the bot by asking Telegram for it (long polling, ADR 0022), so no
 * public address is needed. It has its own virtual thread: a poll waits up to 25 seconds, and the
 * scheduler runs all fixed-delay jobs on one thread.
 *
 * <p>Telegram serves one poller per bot, so the instances share a lease in Redis. If the one that
 * polls dies, another takes over when the lease runs out. Two pollers for a moment do no harm:
 * linking twice gives the same link.
 */
@Component
class TelegramBot implements SmartLifecycle {

    private static final Logger log = LoggerFactory.getLogger(TelegramBot.class);
    static final String LEASE_KEY = "baari:telegram:poller";
    private static final Pattern USERNAME = Pattern.compile("[A-Za-z0-9_]+");

    private final TelegramProperties props;
    private final TelegramApi api;
    private final TelegramLinks links;
    private final StringRedisTemplate redis;
    private final String me = UUID.randomUUID().toString();

    private volatile boolean running;
    private volatile String username;
    private volatile Thread thread;
    private long offset;
    private String lastProblem;

    TelegramBot(TelegramProperties props, TelegramApi api, TelegramLinks links, StringRedisTemplate redis) {
        this.props = props;
        this.api = api;
        this.links = links;
        this.redis = redis;
    }

    /** The bot's name once Telegram confirmed it; empty while Telegram is off or not yet reached. */
    Optional<String> username() {
        return Optional.ofNullable(username);
    }

    @Override
    public void start() {
        if (props.enabled()) {
            running = true;
            thread = Thread.ofVirtual().name("telegram-bot").start(this::run);
        }
    }

    private void run() {
        while (running) {
            Duration pause = Duration.ZERO;
            try {
                if (username == null) {
                    learnName();
                }
                if (holdLease()) {
                    poll();
                } else {
                    pause = TelegramApi.DEFAULT_RETRY;
                }
                lastProblem = null;
            } catch (ChannelUnavailableException e) {
                pause = e.retryAfter();
                report(e);
            } catch (RuntimeException e) {
                pause = TelegramApi.DEFAULT_RETRY;
                report(e);
            }
            sleep(pause);
        }
    }

    private void learnName() {
        String name = api.botUsername();
        if (!USERNAME.matcher(name).matches()) {
            throw new IllegalStateException("Telegram gave no usable bot name");
        }
        username = name;
        log.info("Telegram alerts are on, bot @{}", name);
    }

    /** One request; a message counts as handled only after its link is stored. */
    private void poll() {
        for (TelegramApi.Update update : api.updates(offset)) {
            Optional<String> answer = update.text() == null ? Optional.empty() : links.handle(update);
            offset = update.id() + 1;
            answer.ifPresent(text -> answer(update.chatId(), text));
        }
    }

    private void answer(long chatId, String text) {
        try {
            api.sendMessage(Long.toString(chatId), text);
        } catch (RuntimeException e) {
            // the link is stored, so alerts will still come
            log.warn("Could not answer a Telegram message: {}", e.getMessage());
        }
    }

    /** Takes the lease or extends our own. It outlives the longest poll. */
    boolean holdLease() {
        Duration ttl = Duration.ofSeconds(props.pollSeconds() + 30L);
        if (Boolean.TRUE.equals(redis.opsForValue().setIfAbsent(LEASE_KEY, me, ttl))) {
            return true;
        }
        return me.equals(redis.opsForValue().get(LEASE_KEY)) && Boolean.TRUE.equals(redis.expire(LEASE_KEY, ttl));
    }

    /** Logs a problem once, not every few seconds while it lasts. */
    private void report(RuntimeException e) {
        String problem = String.valueOf(e.getMessage());
        if (running && !problem.equals(lastProblem)) {
            log.warn("Telegram: {}", problem);
        }
        lastProblem = problem;
    }

    private void sleep(Duration pause) {
        try {
            Thread.sleep(pause);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt(); // stop() asked us to end
        }
    }

    @Override
    public void stop() {
        running = false;
        Thread current = thread;
        if (current == null) {
            return;
        }
        current.interrupt();
        try {
            current.join(Duration.ofSeconds(2));
            if (me.equals(redis.opsForValue().get(LEASE_KEY))) {
                redis.delete(LEASE_KEY); // the other instance can take over at once
            }
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        } catch (RuntimeException e) {
            log.debug("The Telegram lease will run out by itself: {}", e.getMessage());
        }
    }

    @Override
    public boolean isRunning() {
        return running;
    }
}
