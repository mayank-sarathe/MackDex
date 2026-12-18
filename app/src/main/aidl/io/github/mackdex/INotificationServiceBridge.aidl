package io.github.mackdex;

import io.github.mackdex.INotificationCallback;
import android.service.notification.StatusBarNotification;

interface INotificationServiceBridge {
    List<StatusBarNotification> getNotifications();
    int getNotificationCount();
    void mCancelNotification(String key);
    void cancelAll();
    void registerCallback(INotificationCallback callback);
}