import {Component,input,signal} from '@angular/core';
import {tr} from './preferences';

@Component({
  selector:'app-reminders',
  template:`
    @if(key() || total()){
      <details>
        <summary>{{tr('Class reminders','कक्षा की याद दिलाएँ')}}</summary>
        <p>{{tr('Optional browser alerts about 15 minutes before class. They continue after sign-out. Use a personal device.','कक्षा से लगभग 15 मिनट पहले ब्राउज़र सूचना। साइन आउट के बाद भी सूचना मिलेगी। निजी डिवाइस पर ही चालू करें।')}}</p>
        @if(active()){<p>✓ {{tr('Enabled on this device','इस डिवाइस पर चालू')}}</p>}
        @else if(ready()){
          <button class="btn small" [disabled]="busy()" (click)="enable()">{{tr('Enable on this device','इस डिवाइस पर चालू करें')}}</button>
        }@else{
          <p>{{tr('Use a supported browser over HTTPS. On iPhone, open the app from your Home Screen.','HTTPS वाला ब्राउज़र उपयोग करें। iPhone पर होम स्क्रीन से ऐप खोलें।')}}</p>
        }
        @if(total() || active()){
          <button class="link" [disabled]="busy()" (click)="disable()">{{tr('Turn off on all devices','सभी डिवाइस पर बंद करें')}}</button>
        }
        <p role="status">{{message()}}</p>
      </details>
    }
  `
})
export class Reminders {
  token=input.required<string>();
  tr=tr;key=signal('');total=signal(0);active=signal(false);ready=signal(false);
  busy=signal(false);message=signal('');
  private registration?:ServiceWorkerRegistration;
  private async api(method:string,data?:object){
    const res=await fetch('/api/student/push',{method,cache:'no-store',
      headers:{'X-Student':this.token(),'Content-Type':'application/json'},body:JSON.stringify(data)});
    if(!res.ok)throw Error();
    return res.status===204?{}:res.json();
  }
  async ngOnInit(){
    try{
      const config=await this.api('GET');
      this.key.set(config.key);this.total.set(config.total);
      if(!config.key || !('serviceWorker' in navigator) || !('PushManager' in window) || !('Notification' in window))return;
      this.registration=await navigator.serviceWorker.ready;
      const sub=await this.registration.pushManager.getSubscription();
      if(sub && config.total)this.active.set((await this.api('PUT',{endpoint:sub.endpoint,check:true})).active);
      this.ready.set(true);
    }catch{this.failure();}
  }
  failure(){this.message.set(tr('Could not update reminders. Check notification permissions and retry.','सूचना की अनुमति जाँचें और फिर कोशिश करें।'));}
  async enable(){
    if(!this.registration)return;
    this.busy.set(true);this.message.set('');
    try{
      const key=this.key().replace(/-/g,'+').replace(/_/g,'/');
      const applicationServerKey=Uint8Array.from(atob(key.padEnd(Math.ceil(key.length/4)*4,'=')),c=>c.charCodeAt(0));
      const sub=await this.registration.pushManager.subscribe({userVisibleOnly:true,applicationServerKey});
      await this.api('PUT',{endpoint:sub.endpoint,check:false});
      this.active.set(true);this.total.update(n=>n+1);
    }catch{this.failure();}
    finally{this.busy.set(false);}
  }
  async disable(){
    this.busy.set(true);this.message.set('');
    try{
      await this.api('DELETE');
      this.total.set(0);
      const own=this.active();this.active.set(false);
      if(own && this.registration)await (await this.registration.pushManager.getSubscription())?.unsubscribe();
      this.message.set(tr('Class reminders are off.','कक्षा की सूचनाएँ बंद हैं।'));
    }catch{this.failure();}
    finally{this.busy.set(false);}
  }
}
