package io.github.mackdex;

import android.service.notification.StatusBarNotification;

interface INotificationCallback {
    void onNotificationPosted(in StatusBarNotification sbn);
    void onNotificationRemoved(in StatusBarNotification sbn);
}