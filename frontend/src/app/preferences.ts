import {signal} from '@angular/core';
export const hindi=signal(false), night=signal(false);
export function tr(en:string,hi:string){return hindi()?hi:en;}
export function preferences(restore=false){
  try {
    if(restore){
      hindi.set(localStorage.getItem('language')==='hi');
      night.set(localStorage.getItem('night')==='true');
    }else{
      localStorage.setItem('language',tr('en','hi'));
      localStorage.setItem('night',String(night()));
    }
  }catch{}
  document.documentElement.lang=tr('en','hi');
  document.documentElement.dataset['night']=String(night());
}
