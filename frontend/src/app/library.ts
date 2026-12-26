import {Component,input,output,signal} from '@angular/core';
import {api,ApiError} from './api';

interface Asset {file_name:string;label:string;bytes:number}
interface Inventory {files:Asset[];used:number;quota:number}

@Component({
  selector:'studio-library',
  template:`
    <div class="asset-panel">
      <p>{{image()?'Photos are public. Use an approved JPG, PNG or WebP.':'Private lessons · MP4 up to 90 MB. Students need course access.'}}</p>
      <label>{{image()?'Upload photo':'Upload recording'}}
        <input type="file" [accept]="image()?'image/jpeg,image/png,image/webp':'video/mp4'" [disabled]="busy()" (change)="upload($event)">
      </label>
      <p role="status">{{note()}}</p>
      @if(data();as library){
        <small>{{size(library.used)}} of {{size(library.quota)}} used across this studio</small>
        <div class="asset-list">
          @for(item of library.files;track item.file_name){
            <button type="button" [disabled]="busy()" (click)="choose(item.file_name)">
              @if(image()){<img loading="lazy" [src]="'/api/photos/'+item.file_name" alt="">}
              <span>{{item.label}} · {{size(item.bytes)}}</span>
            </button>
          }
        </div>
      }
    </div>`
})
export class Library {
  image=input(false);
  selected=output<string>();
  data=signal<Inventory|null>(null);
  note=signal('');busy=signal(false);
  kind(){return this.image()?'image':'lesson';}
  size(n:number){return n<1048576?Math.ceil(n/1024)+' KB':(n/1048576).toFixed(1)+' MB';}
  ngOnInit(){void this.load();}
  async load(){
    try{this.data.set(await api<Inventory>('GET','/api/admin/library/files?kind='+this.kind()));}
    catch{this.note.set('Unable to load your media. Try signing in again.');}
  }
  choose(name:string){
    this.selected.emit((this.image()?'/api/photos/':'private:')+name);
    this.note.set(this.image()?'Photo selected. Publish settings to apply.':'Recording selected. Add a title and publish the lesson.');
  }
  async prepare(file:File){
    const bitmap=await createImageBitmap(file);
    try{
      const scale=Math.min(1,2000/Math.max(bitmap.width,bitmap.height));
      const canvas=document.createElement('canvas');
      canvas.width=Math.max(1,Math.round(bitmap.width*scale));canvas.height=Math.max(1,Math.round(bitmap.height*scale));
      canvas.getContext('2d')!.drawImage(bitmap,0,0,canvas.width,canvas.height);
      return await new Promise<Blob>((resolve,reject)=>canvas.toBlob(b=>b?resolve(b):reject(),file.type==='image/png'?'image/png':'image/jpeg',.91));
    }finally{bitmap.close();}
  }
  async upload(event:Event){
    const input=event.target as HTMLInputElement;
    const file=input.files?.[0];input.value='';
    if(!file||this.busy())return;
    if(file.size>(this.image()?25:90)*1048576)return this.note.set('Choose a smaller file.');
    this.busy.set(true);this.note.set('Uploading… Keep this tab open.');
    try{
      const payload=this.image()?await this.prepare(file):file;
      const label=file.name.slice(0,120);
      const saved=await api<Asset>('POST','/api/admin/library/'+this.kind()+'?label='+encodeURIComponent(label),payload);
      this.choose(saved.file_name);
      await this.load();
    }catch(e){
      this.note.set(e instanceof ApiError && e.status===413?'File exceeds upload or storage limit.':'Upload failed. Check file format, connection and sign-in.');
    }finally{this.busy.set(false);}
  }
}