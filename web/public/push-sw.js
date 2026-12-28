/* Rootines v1.1 Server-Side Start-Time Reminders — Service Worker Push Handler */

self.addEventListener("push", (event) => {
  let payload = {
    title: "Rootines Reminder",
    body: "Time to start your routine!",
    routineId: null,
    childId: null,
    url: "/",
    tag: "rootines-start-reminder"
  };

  if (event.data) {
    try {
      const parsed = event.data.json();
      if (parsed && typeof parsed === "object") {
        payload = {
          title: typeof parsed.title === "string" && parsed.title ? parsed.title : payload.title,
          body: typeof parsed.body === "string" && parsed.body ? parsed.body : payload.body,
          routineId: typeof parsed.routineId === "string" && parsed.routineId ? parsed.routineId : null,
          childId: typeof parsed.childId === "string" && parsed.childId ? parsed.childId : null,
          url: typeof parsed.url === "string" && parsed.url ? parsed.url : payload.url,
          tag: typeof parsed.tag === "string" && parsed.tag ? parsed.tag : payload.tag
        };
      }
    } catch {
      const text = event.data.text();
      if (text) payload.body = text;
    }
  }

  const options = {
    body: payload.body,
    icon: "icons/icon-192.png",
    badge: "icons/icon-192.png",
    tag: payload.tag,
    renotify: true,
    data: {
      url: payload.url,
      routineId: payload.routineId,
      childId: payload.childId
    }
  };

  if (payload.routineId) {
    options.actions = [{ action: "start", title: "Start Now" }];
  }

  event.waitUntil(self.registration.showNotification(payload.title, options));
});

self.addEventListener("notificationclick", (event) => {
  event.notification.close();

  const data = event.notification.data || {};
  const routineId = typeof data.routineId === "string" ? data.routineId : null;
  const childId = typeof data.childId === "string" ? data.childId : null;
  const relativeUrl = typeof data.url === "string" && data.url ? data.url : "/";
  const targetUrl = new URL(relativeUrl, self.registration.scope).href;

  event.waitUntil(
    self.clients.matchAll({ type: "window", includeUncontrolled: true }).then((windowClients) => {
      for (const client of windowClients) {
        if (client.url.startsWith(self.registration.scope) && "focus" in client) {
          if (routineId) {
            client.postMessage({ type: "ROOTINES_START_ROUTINE", routineId });
          } else if (childId) {
            client.postMessage({ type: "ROOTINES_OPEN_TIMER", childId });
          }
          return client.focus();
        }
      }
      if (self.clients.openWindow) {
        return self.clients.openWindow(targetUrl);
      }
      return undefined;
    })
  );
});
