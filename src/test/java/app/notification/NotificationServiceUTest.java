package app.notification;

import app.event.AccountClosed;
import app.notification.client.NotificationClient;
import app.notification.client.dto.UpsertPreferenceRequest;
import app.notification.service.NotificationService;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;

class NotificationServiceUTest {

    @Test
    @DisplayName("The other service forgets the address, too")
    void whenAnAccountIsClosed_thenItGetsNoMoreEMails() {
        NotificationClient client = mock(NotificationClient.class);
        UUID userId = UUID.randomUUID();

        new NotificationService(client).on(new AccountClosed(userId));

        ArgumentCaptor<UpsertPreferenceRequest> request = ArgumentCaptor.forClass(UpsertPreferenceRequest.class);
        verify(client).upsertPreference(request.capture());
        assertThat(request.getValue().getUserId()).isEqualTo(userId);
        assertThat(request.getValue().isNotificationEnabled()).isFalse();
        assertThat(request.getValue().getContactInfo()).isNull();
    }
}
