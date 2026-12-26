// Never persist pages, credentials, API responses or purchased media.
self.addEventListener('fetch',event=>{
  if(event.request.mode==='navigate') event.respondWith(fetch(event.request).catch(()=>
    new Response('<h1>You are offline</h1><p>Reconnect and reload to see your classes.</p>',
      {headers:{'Content-Type':'text/html; charset=utf-8','Cache-Control':'no-store'}})));
});

self.addEventListener('push',event=>{
  const hi=self.navigator.language.startsWith('hi');
  event.waitUntil(self.registration.showNotification(hi?'कक्षा की याद':'Class reminder',{
    body:hi?'आपकी कक्षा जल्द शुरू होगी। विवरण के लिए ऐप खोलें।':'Your class starts soon. Open your student space for details.',
    tag:'studio-class',renotify:true
  }));
});
self.addEventListener('notificationclick',event=>{
  event.notification.close();
  event.waitUntil(self.clients.matchAll({type:'window',includeUncontrolled:true}).then(list=>{
    const student=list.find(client=>new URL(client.url).pathname==='/student-login');
    return student?student.focus():self.clients.openWindow('/student-login');
  }));
});
