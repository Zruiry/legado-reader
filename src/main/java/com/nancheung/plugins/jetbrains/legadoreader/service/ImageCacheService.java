package com.nancheung.plugins.jetbrains.legadoreader.service;

import com.intellij.openapi.application.ApplicationManager;
import com.intellij.openapi.application.PathManager;
import com.intellij.openapi.components.Service;
import com.intellij.util.concurrency.AppExecutorUtil;
import lombok.extern.slf4j.Slf4j;
import org.jetbrains.annotations.NotNull;

import javax.imageio.ImageIO;
import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.Comparator;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.Consumer;
import java.util.function.Supplier;
import java.util.stream.Stream;

/**
 * 图片缓存服务（Application Service）
 * 封面与正文插图共享同一套「内存 LRU + 磁盘缓存」两级缓存
 * <p>
 * 内存按字节数限容，磁盘按容量与 TTL 清理；磁盘缓存使封面在离线或重启后仍可显示
 *
 * @author NanCheung
 */
@Slf4j
@Service
public final class ImageCacheService {

    /**
     * 内存缓存字节上限
     */
    private static final long MAX_MEMORY_BYTES = 32L * 1024 * 1024;

    /**
     * 磁盘缓存字节上限
     */
    private static final long MAX_DISK_BYTES = 128L * 1024 * 1024;

    /**
     * 磁盘缓存有效期
     */
    private static final long DISK_TTL_MS = 7L * 24 * 60 * 60 * 1000;

    /**
     * 访问顺序的内存缓存
     */
    private final LinkedHashMap<String, byte[]> memory = new LinkedHashMap<>(16, 0.75f, true);

    private long memoryBytes;

    /**
     * 在途请求去重：同一图片并发只下载一次
     */
    private final Set<String> loadingKeys = ConcurrentHashMap.newKeySet();

    private final AtomicBoolean diskCleanupRunning = new AtomicBoolean();

    public static ImageCacheService getInstance() {
        return ApplicationManager.getApplication().getService(ImageCacheService.class);
    }

    /**
     * 异步加载图片
     * 依次尝试内存、磁盘、回源；解码与回调都在 EDT 执行，调用方无需关心线程
     *
     * @param key      缓存键（一般用图片地址）
     * @param loader   回源加载器（返回图片原始字节）
     * @param onLoaded 加载成功回调（EDT 线程）
     */
    public void load(@NotNull String key, @NotNull Supplier<byte[]> loader, @NotNull Consumer<BufferedImage> onLoaded) {
        byte[] cached = getFromMemory(key);
        if (cached != null) {
            deliver(cached, onLoaded);
            return;
        }

        if (!loadingKeys.add(key)) {
            return;
        }

        CompletableFuture.runAsync(() -> {
            try {
                byte[] data = readFromDisk(key);
                if (data == null) {
                    data = loader.get();
                    writeToDisk(key, data);
                }
                putToMemory(key, data);
                deliver(data, onLoaded);
            } catch (Exception e) {
                log.debug("图片加载失败: {}", key, e);
            } finally {
                loadingKeys.remove(key);
            }
        }, AppExecutorUtil.getAppExecutorService());
    }

    /**
     * 同步读取内存缓存中的图片（用于重绘时避免闪烁）
     *
     * @return 已解码图片，未缓存时返回 null
     */
    public BufferedImage getCachedImage(@NotNull String key) {
        byte[] data = getFromMemory(key);
        return data == null ? null : decode(data);
    }

    /**
     * 清空内存缓存（磁盘缓存保留）
     */
    public void clearMemory() {
        synchronized (memory) {
            memory.clear();
            memoryBytes = 0;
        }
    }

    // ==================== 内存缓存 ====================

    private synchronized byte[] getFromMemory(String key) {
        return memory.get(key);
    }

    private synchronized void putToMemory(String key, byte[] data) {
        if (data == null || data.length == 0) {
            return;
        }

        byte[] previous = memory.put(key, data);
        memoryBytes += data.length - (previous == null ? 0 : previous.length);

        Iterator<Map.Entry<String, byte[]>> iterator = memory.entrySet().iterator();
        while (memoryBytes > MAX_MEMORY_BYTES && iterator.hasNext()) {
            Map.Entry<String, byte[]> eldest = iterator.next();
            memoryBytes -= eldest.getValue().length;
            iterator.remove();
        }
    }

    // ==================== 磁盘缓存 ====================

    private byte[] readFromDisk(String key) {
        Path file = cacheFile(key);
        if (file == null || !Files.isRegularFile(file)) {
            return null;
        }

        try {
            if (System.currentTimeMillis() - Files.getLastModifiedTime(file).toMillis() > DISK_TTL_MS) {
                Files.deleteIfExists(file);
                return null;
            }
            return Files.readAllBytes(file);
        } catch (IOException e) {
            log.debug("读取图片磁盘缓存失败: {}", file, e);
            return null;
        }
    }

    private void writeToDisk(String key, byte[] data) {
        Path file = cacheFile(key);
        if (file == null || data == null || data.length == 0) {
            return;
        }

        try {
            Path parent = file.getParent();
            if (parent != null) {
                Files.createDirectories(parent);
            }

            // 先写临时文件再原子替换，避免读到写了一半的图片
            Path temp = file.resolveSibling(file.getFileName() + ".tmp");
            Files.write(temp, data);
            Files.move(temp, file, StandardCopyOption.REPLACE_EXISTING);
        } catch (IOException e) {
            log.debug("写入图片磁盘缓存失败: {}", file, e);
            return;
        }

        cleanupDiskCache();
    }

    /**
     * 按 TTL 与容量上限清理磁盘缓存
     * 清理在后台线程执行，且同一时刻只允许一个清理任务
     */
    private void cleanupDiskCache() {
        if (!diskCleanupRunning.compareAndSet(false, true)) {
            return;
        }

        CompletableFuture.runAsync(() -> {
            try {
                Path dir = cacheDirectory();
                if (!Files.isDirectory(dir)) {
                    return;
                }

                long now = System.currentTimeMillis();
                long total = 0;
                List<Path> files;

                try (Stream<Path> stream = Files.list(dir)) {
                    files = stream
                            .filter(Files::isRegularFile)
                            .sorted(Comparator.comparingLong(this::lastModified))
                            .toList();
                }

                for (Path file : files) {
                    long modified = lastModified(file);
                    if (now - modified > DISK_TTL_MS) {
                        Files.deleteIfExists(file);
                        continue;
                    }
                    total += size(file);
                }

                // 仍超容量时从最旧的文件开始删除
                for (Path file : files) {
                    if (total <= MAX_DISK_BYTES) {
                        break;
                    }
                    if (!Files.isRegularFile(file)) {
                        continue;
                    }
                    long size = size(file);
                    Files.deleteIfExists(file);
                    total -= size;
                }
            } catch (Exception e) {
                log.debug("清理图片磁盘缓存失败", e);
            } finally {
                diskCleanupRunning.set(false);
            }
        }, AppExecutorUtil.getAppExecutorService());
    }

    private Path cacheFile(String key) {
        try {
            return cacheDirectory().resolve(hash(key) + ".img");
        } catch (Exception e) {
            log.debug("生成图片缓存路径失败: {}", key, e);
            return null;
        }
    }

    private Path cacheDirectory() {
        return Path.of(PathManager.getSystemPath(), "legado-reader", "image-cache");
    }

    /**
     * 用 SHA-256 十六进制作为文件名，避免非法字符与路径穿越
     */
    private String hash(String key) {
        try {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            byte[] bytes = digest.digest(key.getBytes(StandardCharsets.UTF_8));

            StringBuilder builder = new StringBuilder(bytes.length * 2);
            for (byte b : bytes) {
                builder.append(Character.forDigit((b >> 4) & 0xF, 16));
                builder.append(Character.forDigit(b & 0xF, 16));
            }
            return builder.toString();
        } catch (NoSuchAlgorithmException e) {
            throw new UncheckedIOException(new IOException("SHA-256 不可用", e));
        }
    }

    private long lastModified(Path file) {
        try {
            return Files.getLastModifiedTime(file).toMillis();
        } catch (IOException e) {
            return 0L;
        }
    }

    private long size(Path file) {
        try {
            return Files.size(file);
        } catch (IOException e) {
            return 0L;
        }
    }

    private void deliver(byte[] data, Consumer<BufferedImage> onLoaded) {
        BufferedImage image = decode(data);
        if (image == null) {
            return;
        }
        ApplicationManager.getApplication().invokeLater(() -> onLoaded.accept(image));
    }

    private BufferedImage decode(byte[] data) {
        try {
            return ImageIO.read(new ByteArrayInputStream(data));
        } catch (IOException e) {
            log.debug("图片解码失败", e);
            return null;
        }
    }
}
