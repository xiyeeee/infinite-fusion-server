package com.xiye.infinitefusion.storage;

import org.springframework.boot.context.properties.ConfigurationProperties;

@ConfigurationProperties(prefix = "infinite-fusion.storage")
public class StorageProperties {
    private String root = System.getProperty("user.home") + "/.infinite-fusion/storage";
    private long maxFileBytes = 128 * 1024 * 1024;

    public String getRoot() {
        return root;
    }

    public void setRoot(String root) {
        this.root = root;
    }

    public long getMaxFileBytes() {
        return maxFileBytes;
    }

    public void setMaxFileBytes(long maxFileBytes) {
        this.maxFileBytes = maxFileBytes;
    }
}
