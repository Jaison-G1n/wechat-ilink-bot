package com.example.ilinkbot.storage;

import java.nio.file.Path;

public interface MediaStorageService {
    StoredMedia store(MediaStorageRequest request);
    void delete(String relativeStoragePath);
    boolean exists(String relativeStoragePath);
    Path resolve(String relativeStoragePath);
    Path resolveExisting(String relativeStoragePath);
}
