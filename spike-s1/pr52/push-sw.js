/* Rootines notifications — Service Worker push, message, and click handlers */

// One at a time: a clear that follows a show must find it, and Chromium drops a notification
// that is still being shown when getNotifications() runs.
let notificationQueue = Promise.resolve();

function enqueue(work) {
  notificationQueue = notificationQueue.then(work, work);
  return notificationQueue;
}

async function getShown(tag) {
  if (typeof self.registration.getNotifications !== "function") return [];
  return self.registration.getNotifications({ tag });
}

function seqOf(notification) {
  const seq = notification.data && notification.data.seq;
  return typeof seq === "number" ? seq : 0;
}

/** Shows one running routine notification per child, never going back to an older step. */
async function showRun(title, options) {
  const before = await getShown(options.tag);
  if (before.some((shown) => seqOf(shown) > options.data.seq)) return;
  await self.registration.showNotification(title, options);
  // Some devices ignore the tag and stack notifications instead of replacing them
  const after = await getShown(options.tag);
  for (const shown of after) {
    if (seqOf(shown) < options.data.seq) shown.close();
  }
}

async function isRootinesVisible() {
  const windows = await self.clients.matchAll({ type: "window", includeUncontrolled: true });
  return windows.some(
    (client) =>
      client.url.startsWith(self.registration.scope) && client.visibilityState === "visible"
  );
}

self.addEventListener("message", (event) => {
  const data = event.data;
  if (!data || typeof data !== "object") return;
  if (data.type === "ROOTINES_SHOW_STEP" && data.notification) {
    const { title, body, tag, childId, url, seq } = data.notification;
    event.waitUntil(
      enqueue(() =>
        showRun(title, {
          body,
          icon: "icons/icon-192.png",
          badge: "icons/icon-192.png",
          tag,
          silent: true,
          renotify: false,
          data: { url, routineId: null, childId, seq }
        })
      )
    );
  } else if (data.type === "ROOTINES_CLEAR_STEP" && typeof data.childId === "string") {
    event.waitUntil(
      enqueue(async () => {
        for (const shown of await getShown(`rootines-run-${data.childId}`)) shown.close();
      })
    );
  }
});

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
          tag: typeof parsed.tag === "string" && parsed.tag ? parsed.tag : payload.tag,
          silent: parsed.silent === true,
          hideWhenOpen: parsed.hideWhenOpen === true,
          seq: typeof parsed.seq === "number" ? parsed.seq : null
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
    silent: payload.silent === true,
    renotify: payload.silent !== true,
    data: {
      url: payload.url,
      routineId: payload.routineId,
      childId: payload.childId
    }
  };

  if (payload.routineId) {
    options.actions = [{ action: "start", title: "Start Now" }];
  }

  if (typeof payload.seq === "number") {
    options.data.seq = payload.seq;
    event.waitUntil(
      enqueue(async () => {
        if (payload.hideWhenOpen && (await isRootinesVisible())) return;
        await showRun(payload.title, options);
      })
    );
    return;
  }

  event.waitUntil(enqueue(() => self.registration.showNotification(payload.title, options)));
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
