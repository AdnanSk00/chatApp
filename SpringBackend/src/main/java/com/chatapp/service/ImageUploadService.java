package com.chatapp.service;

public interface ImageUploadService {

    String uploadImage(String imageData);

    default String uploadProfileImage(String imageData) {
        return uploadImage(imageData);
    }
}
