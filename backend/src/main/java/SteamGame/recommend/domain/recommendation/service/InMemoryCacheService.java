package SteamGame.recommend.domain.recommendation.service;

import tools.jackson.core.JacksonException;
import tools.jackson.databind.ObjectMapper;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;

import java.time.Duration;
import java.time.LocalDateTime;
import java.util.*;
import java.util.concurrent.ConcurrentHashMap;

@Slf4j
@Service
public class InMemoryCacheService {

    // 미니 게임 세션 등이 쌓여도 메모리가 끝없이 늘지 않게 둔 상한, 요청 횟수 제한을 넘어온 경우의 2차 방어임
    static final int DEFAULT_MAX_ENTRIES = 50_000;

    private final Map<String, CacheItem> cache = new ConcurrentHashMap<>();
    private final ObjectMapper objectMapper;
    private final int maxEntries;

    // 생성자가 둘이라 스프링이 쓸 쪽을 지정함, 상한을 받는 쪽은 테스트용
    @Autowired
    public InMemoryCacheService(ObjectMapper objectMapper) {
        this(objectMapper, DEFAULT_MAX_ENTRIES);
    }

    InMemoryCacheService(ObjectMapper objectMapper, int maxEntries) {
        this.objectMapper = objectMapper;
        this.maxEntries = maxEntries;
    }

    // 새 키를 넣을 때 상한에 닿았으면 만료된 항목부터 치우고, 그래도 차 있으면 가장 먼저 만료될 항목 하나를 내보냄
    // 만료 시각이 없는 항목은 내보낼 대상에서 뺌, 상한을 몇 개 넘는 정도의 경합은 허용함
    private void store(String key, CacheItem item) {
        if (!cache.containsKey(key) && cache.size() >= maxEntries) {
            cache.entrySet().removeIf(entry -> entry.getValue().isExpired());
            if (cache.size() >= maxEntries) {
                cache.entrySet().stream()
                        .filter(entry -> entry.getValue().getExpireTime() != null)
                        .min(Comparator.comparing(entry -> entry.getValue().getExpireTime()))
                        .ifPresent(entry -> cache.remove(entry.getKey()));
                log.warn("Cache reached {} entries, evicted the soonest-expiring item", maxEntries);
            }
        }
        cache.put(key, item);
    }

    // Save/Enquire String
    public void set(String key, String value, Duration ttl) {
        LocalDateTime expireTime = ttl != null ? LocalDateTime.now().plus(ttl) : null;
        store(key, new CacheItem(value, expireTime, CacheType.STRING));
        log.debug("Cache set: key={}, ttl={}", key, ttl);
    }

    public String get(String key) {
        CacheItem item = cache.get(key);
        if (item == null || item.isExpired()) {
            if (item != null && item.isExpired()) {
                cache.remove(key);
                log.debug("Cache expired and removed: key={}", key);
            }
            return null;
        }
        return (String) item.getValue();
    }

    // Save/Enquire Objects (JSON Serialization)
    public <T> void setObject(String key, T object, Duration ttl) {
        try {
            String json = objectMapper.writeValueAsString(object);
            LocalDateTime expireTime = ttl != null ? LocalDateTime.now().plus(ttl) : null;
            store(key, new CacheItem(json, expireTime, CacheType.OBJECT));
            log.debug("Cache setObject: key={}, type={}, ttl={}", key, object.getClass().getSimpleName(), ttl);
        } catch (JacksonException e) {
            log.error("Failed to serialize object for cache: key={}", key, e);
        }
    }

    public <T> Optional<T> getObject(String key, Class<T> type) {
        CacheItem item = cache.get(key);
        if (item == null || item.isExpired()) {
            if (item != null && item.isExpired()) {
                cache.remove(key);
            }
            return Optional.empty();
        }

        try {
            T object = objectMapper.readValue((String) item.getValue(), type);
            return Optional.of(object);
        } catch (JacksonException e) {
            log.error("Failed to deserialize object from cache: key={}, type={}", key, type.getSimpleName(), e);
            cache.remove(key); // Remove corrupted cache
            return Optional.empty();
        }
    }

    // Save/Changing List
    public void setList(String key, List<String> list, Duration ttl) {
        LocalDateTime expireTime = ttl != null ? LocalDateTime.now().plus(ttl) : null;
        store(key, new CacheItem(new ArrayList<>(list), expireTime, CacheType.LIST));
        log.debug("Cache setList: key={}, size={}, ttl={}", key, list.size(), ttl);
    }

    @SuppressWarnings("unchecked")
    public List<String> getList(String key) {
        CacheItem item = cache.get(key);
        if (item == null || item.isExpired()) {
            if (item != null && item.isExpired()) {
                cache.remove(key);
            }
            return new ArrayList<>();
        }
        return new ArrayList<>((List<String>) item.getValue());
    }

    // Check key presence
    public boolean hasKey(String key) {
        CacheItem item = cache.get(key);
        if (item != null && item.isExpired()) {
            cache.remove(key);
            return false;
        }
        return item != null;
    }

    // delete cache
    public boolean delete(String key) {
        boolean existed = cache.containsKey(key);
        cache.remove(key);
        log.debug("Cache delete: key={}, existed={}", key, existed);
        return existed;
    }

    // Expiration Time Inquiry (seconds)
    public long getExpire(String key) {
        CacheItem item = cache.get(key);
        if (item == null || item.getExpireTime() == null) {
            return -1;
        }

        long secondsUntilExpiry = java.time.Duration.between(LocalDateTime.now(), item.getExpireTime()).getSeconds();
        return Math.max(secondsUntilExpiry, -1);
    }

    // 만료 캐시 청소 (5분 주기)
    @Scheduled(fixedRate = 300000)
    public void cleanupExpiredCache() {
        int beforeSize = cache.size();
        cache.entrySet().removeIf(entry -> entry.getValue().isExpired());
        int afterSize = cache.size();

        if (beforeSize != afterSize) {
            log.debug("Cache cleanup completed: removed {} items, remaining {}",
                    beforeSize - afterSize, afterSize);
        }
    }

    // Cache Statistics
    public Map<String, Object> getCacheStats() {
        Map<String, Object> stats = new HashMap<>();
        stats.put("totalKeys", cache.size());
        stats.put("stringKeys", cache.values().stream().mapToInt(item -> item.getType() == CacheType.STRING ? 1 : 0).sum());
        stats.put("objectKeys", cache.values().stream().mapToInt(item -> item.getType() == CacheType.OBJECT ? 1 : 0).sum());
        stats.put("listKeys", cache.values().stream().mapToInt(item -> item.getType() == CacheType.LIST ? 1 : 0).sum());
        return stats;
    }

    // Cache Item Class
    private static class CacheItem {
        private final Object value;
        private final LocalDateTime expireTime;
        private final CacheType type;

        public CacheItem(Object value, LocalDateTime expireTime, CacheType type) {
            this.value = value;
            this.expireTime = expireTime;
            this.type = type;
        }

        public Object getValue() { return value; }
        public LocalDateTime getExpireTime() { return expireTime; }
        public CacheType getType() { return type; }

        public boolean isExpired() {
            return expireTime != null && LocalDateTime.now().isAfter(expireTime);
        }
    }

    private enum CacheType {
        STRING, OBJECT, LIST
    }
}