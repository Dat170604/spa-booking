package com.spa.spabookingservice.service;

public interface PasswordResetService {

    /** Luôn trả về thành công dù email có tồn tại hay không (chống dò tài khoản). */
    void requestReset(String email);

    void resetPassword(String token, String newPassword);
}
