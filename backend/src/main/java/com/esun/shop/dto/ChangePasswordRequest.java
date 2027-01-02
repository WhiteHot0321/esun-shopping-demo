package com.esun.shop.dto;

import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

public class ChangePasswordRequest {
    @NotBlank(message = "目前密碼不可為空")
    @Schema(description = "目前的密碼", example = "correct-horse-battery")
    private String currentPassword;

    @NotBlank(message = "新密碼不可為空")
    @Size(min = 8, message = "密碼長度至少需 8 碼")
    @Schema(description = "新密碼，至少 8 碼", example = "new-correct-horse-battery")
    private String newPassword;

    public String getCurrentPassword() {
        return currentPassword;
    }

    public void setCurrentPassword(String currentPassword) {
        this.currentPassword = currentPassword;
    }

    public String getNewPassword() {
        return newPassword;
    }

    public void setNewPassword(String newPassword) {
        this.newPassword = newPassword;
    }
}
