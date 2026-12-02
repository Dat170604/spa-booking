package com.spa.spabookingservice.service.impl;

import com.spa.spabookingservice.entity.NotificationEntity;
import com.spa.spabookingservice.entity.UserEntity;
import com.spa.spabookingservice.repository.NotificationRepository;
import com.spa.spabookingservice.repository.UserRepository;
import com.spa.spabookingservice.service.NotificationService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.messaging.simp.SimpMessagingTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;

import java.util.List;

@Slf4j
@Service
@RequiredArgsConstructor
public class NotificationServiceImpl implements NotificationService {

    private final NotificationRepository notificationRepository;
    private final UserRepository userRepository;
    private final SimpMessagingTemplate messagingTemplate;

    @Override
    @Transactional
    public void sendToUser(String recipientEmail, String title, String message, String type, String targetUrl) {
        NotificationEntity saved = notificationRepository.save(NotificationEntity.builder()
                .recipientEmail(recipientEmail)
                .title(title)
                .message(message)
                .type(type)
                .targetUrl(targetUrl)
                .build());

        pushAfterCommit(recipientEmail, saved);
    }

    /** Chỉ đẩy WebSocket sau khi DB đã COMMIT để client không nhận thông báo của dữ liệu bị rollback. */
    private void pushAfterCommit(String email, NotificationEntity saved) {
        Runnable push = () -> {
            try {
                messagingTemplate.convertAndSendToUser(email, "/queue/notifications", saved);
            } catch (Exception e) {
                log.warn("Không đẩy được thông báo realtime tới {}: {}", email, e.getMessage());
            }
        };
        if (TransactionSynchronizationManager.isSynchronizationActive()) {
            TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
                @Override
                public void afterCommit() {
                    push.run();
                }
            });
        } else {
            push.run();
        }
    }

    @Override
    @Transactional
    public void sendToAllAdmins(String title, String message, String type, String targetUrl) {
        List<UserEntity> admins = userRepository.findAllByRoleName("ROLE_ADMIN");
        for (UserEntity admin : admins) {
            sendToUser(admin.getEmail(), title, message, type, targetUrl);
        }
    }

    @Override
    @Transactional(readOnly = true)
    public List<NotificationEntity> getMyNotifications(String email) {
        return notificationRepository.findTop20ByRecipientEmailOrderByCreatedAtDesc(email);
    }

    @Override
    @Transactional(readOnly = true)
    public long getUnreadCount(String email) {
        return notificationRepository.countByRecipientEmailAndReadFalse(email);
    }

    @Override
    @Transactional
    public void markAsRead(Long id, String email) {
        notificationRepository.findById(id).ifPresent(n -> {
            if (n.getRecipientEmail().equals(email)) {
                n.setRead(true);
                notificationRepository.save(n);
            }
        });
    }

    @Override
    @Transactional
    public void markAllAsRead(String email) {
        notificationRepository.markAllAsReadByEmail(email);
    }
}