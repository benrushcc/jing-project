package io.jingproject.net;

import io.jingproject.common.ConfigurationFactory;

import java.time.Duration;
import java.util.function.Predicate;

public record NetConfig (
        int threadPairs,
        String pollerThreadNamePrefix,
        long pollerArenaSize,
        int pollerArenaShrinkThreshold,
        int pollerArenaInitialPages,
        int pollerMaxEvents,
        long pollerPerReadSize,
        int pollerBatchSize,
        Duration connectTimeout,
        Duration shutdownTimeout,
        String workerThreadNamePrefix,
        long workerArenaSize,
        int workerArenaShrinkThreshold,
        int workerArenaInitialPages,
        int workerQueueSize,
        int workerBatchSize
) {
    private static final long KB = 1024L;
    private static final long MB = 1024L * KB;
    private static final long GB = 1024L * MB;

    public static NetConfig create() {
        int threadPairs = parseIntConf("jing.net.threadpairs", 1, Runtime.getRuntime().availableProcessors(), 4);
        String pollerThreadNamePrefix = parseStrConf("jing.net.poller.prefix", s -> s == null || s.isBlank(), "jing-poller-");
        long pollerArenaSize = parseSizeConf("jing.net.poller.arenasize", 16 * KB, GB, 64 * MB);
        int pollerArenaShrinkThreshold = parseIntConf("jing.net.poller.arenashrinkthreshold", 1, 16, 4);
        int pollerArenaInitialPages = parseIntConf("jing.net.poller.arenainitialpages", 1, 1024, 4);
        int pollerMaxEvents = parseIntConf("jing.net.poller.maxevents", 16, 4096, 1024);
        long pollerPerReadSize = parseSizeConf("jing.poller.perreadsize", 4 * KB, 4 * GB, 64 * KB);
        int pollerBatchSize = parseIntConf("jing.poller.batchsize", 1, 4096, 1024);
        Duration connectTimeout = Duration.ofMillis(parseIntConf("jing.poller.connecttimeout", 100, 60000, 15000));
        Duration shutdownTimeout = Duration.ofMillis(parseIntConf("jing.poller.shutdowntimeout", 5000, 60000, 15000));
        String workerThreadNamePrefix = parseStrConf("jing.net.worker.prefix", s -> s == null || s.isBlank(), "jing-worker-");
        long workerArenaSize = parseSizeConf("jing.net.worker.arenasize", 16 * KB, 2 * GB, 128 * MB);
        int workerArenaShrinkThreshold = parseIntConf("jing.net.worker.arenashrinkthreshold", 1, 16, 2);
        int workerArenaInitialPages = parseIntConf("jing.net.worker.arenainitialpages", 1, 1024, 16);
        int workerQueueSize = parseIntConf("jing.net.worker.queuesize", 16, 4096, 1024);
        int workerBatchSize = parseIntConf("jing.net.worker.batchsize", 16, 4096, 1024);
        return new NetConfig(threadPairs, pollerThreadNamePrefix, pollerArenaSize, pollerArenaShrinkThreshold,
                pollerArenaInitialPages, pollerMaxEvents, pollerPerReadSize, pollerBatchSize, connectTimeout,
                shutdownTimeout, workerThreadNamePrefix, workerArenaSize, workerArenaShrinkThreshold, workerArenaInitialPages,
                workerQueueSize, workerBatchSize);
    }

    private static int parseIntConf(String key, int min, int max, int defaultValue) {
        int conf = ConfigurationFactory.confAsInt(key, defaultValue);
        if(conf < min || conf > max) {
            throw new NetException("int value out of range, key : " + key + ", value : " + conf);
        }
        return conf;
    }

    private static long parseLongConf(String key, long min, long max, long defaultValue) {
        long conf = ConfigurationFactory.confAsLong(key, defaultValue);
        if(conf < min || conf > max) {
            throw new NetException("long value out of range, key : " + key + ", value : " + conf);
        }
        return conf;
    }

    private static String parseStrConf(String key, Predicate<String> predicate, String defaultValue) {
        String conf = ConfigurationFactory.conf(key, defaultValue);
        if(predicate.test(conf)) {
            throw new NetException("illegal str value, key : " + key + " , value : " + conf);
        }
        return conf;
    }

    private static long parseSizeConf(String key, long min, long max, long defaultValue) {
        String conf = ConfigurationFactory.conf(key, "");
        if(conf == null || conf.isBlank()) {
            return defaultValue;
        }
        try {
            int len = conf.length();
            if(len > 2 && (conf.charAt(len - 1) == 'B' || conf.charAt(len - 1) == 'b')) {
                long v = Long.parseLong(conf.substring(0, len - 2));
                char c = conf.charAt(len - 2);
                if(c == 'G' || c == 'g') {
                    v = Math.multiplyExact(v, GB);
                }
                if(c == 'M' || c == 'm') {
                    v = Math.multiplyExact(v, MB);
                }
                if(c == 'K' || c == 'k') {
                    v = Math.multiplyExact(v, KB);
                }
                if(v < min || v > max) {
                    throw new NetException("size value out of range, key : " + key + ", value : " + conf);
                }
                return v;
            }
            return parseLongConf(key, min, max, defaultValue);
        } catch (NumberFormatException e) {
            throw new NetException("illegal number format : " + conf);
        } catch (ArithmeticException e) {
            throw new NetException("size value out of range, key : " + key + ", value : " + conf);
        }
    }

}
