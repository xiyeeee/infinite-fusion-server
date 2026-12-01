package com.xiye.infinitefusion.storage;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.Set;
import java.util.UUID;
import java.util.regex.Pattern;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Component;
import org.springframework.web.server.ResponseStatusException;

@Component
public class AssetStorage {
    private static final Set<String> EXTENSIONS = Set.of("png", "jpg", "glb");
    private static final Pattern KEY = Pattern.compile("^[a-f0-9-]{36}\\.(png|jpg|glb)$");
    private final Path root;
    private final long maxFileBytes;

    public AssetStorage(StorageProperties properties) {
        this.root = Path.of(properties.getRoot()).toAbsolutePath().normalize();
        this.maxFileBytes = properties.getMaxFileBytes();
        try {
            Files.createDirectories(root);
        } catch (IOException exception) {
            throw new IllegalStateException("无法创建资产存储目录", exception);
        }
    }

    public String save(byte[] bytes, String extension) {
        if (!EXTENSIONS.contains(extension)) {
            throw new IllegalArgumentException("不支持的资产类型");
        }
        if (bytes.length == 0 || bytes.length > maxFileBytes) {
            throw new ResponseStatusException(HttpStatus.PAYLOAD_TOO_LARGE, "资产大小超过限制");
        }
        String key = UUID.randomUUID() + "." + extension;
        Path destination = resolve(key);
        Path temporary = null;
        try {
            temporary = Files.createTempFile(root, ".asset-", ".tmp");
            Files.write(temporary, bytes);
            Files.move(temporary, destination, StandardCopyOption.ATOMIC_MOVE);
            return key;
        } catch (IOException exception) {
            throw new ResponseStatusException(HttpStatus.INTERNAL_SERVER_ERROR, "资产保存失败");
        } finally {
            if (temporary != null) {
                try {
                    Files.deleteIfExists(temporary);
                } catch (IOException ignored) {
                    // 临时文件清理失败不影响已写入资产。
                }
            }
        }
    }

    public byte[] read(String key) {
        try {
            return Files.readAllBytes(resolve(key));
        } catch (IOException exception) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, "资产不存在");
        }
    }

    private Path resolve(String key) {
        if (key == null || !KEY.matcher(key).matches()) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, "资产不存在");
        }
        Path path = root.resolve(key).normalize();
        if (!root.equals(path.getParent()) || Files.isSymbolicLink(path)) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, "资产不存在");
        }
        return path;
    }
}
