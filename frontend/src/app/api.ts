import { environment } from '../environments/environment';
import { CLASSES, PROGRAMMES } from './brand';

export interface ClassSlot { id?: number; day: number; time: string; name: string; min: number; level: string }
export interface SignUp {
  id: number; kind: string; offer: string; batch: string | null; name: string;
  phone: string; email: string | null; status: 'new' | 'contacted'; createdAt: string;
}
export interface Seats { id: string; capacity: number; taken: number }

export interface Product { slug: string; name: string; price: number }
export interface Order { keyId: string; orderId: string; amount: number }
export interface Purchase { orderId: string; slug: string; amount: number; name: string; phone: string; status: 'pending' | 'paid' | 'partial' | 'refunded'; refunded?:number; paymentId?:string;
  checkedAt?:string; checkFailed?:boolean; canRefund?:boolean; receipt?:string; refundId?:string;
  requestAmount?:number; refundState?:'pending'|'unknown'|'processed'|'failed'; createdAt: string }

export class ApiError extends Error {
  constructor(readonly status: number) { super('HTTP ' + status); }
}

/** Admin login lives in memory only, so it is gone when the page is closed or reloaded. */
let authorization = '',token='';
export async function authenticate(code:string){
  const result=await api<{token?:string;role:string}>('POST','/api/admin/session',{code});
  token=result.token||'';
  return result.role;
}
export function endSession(){
  if(token) void api('DELETE','/api/admin/session').catch(()=>{});
  token='';setLogin('','');
}
export function setLogin(user: string, password: string) {
  const bytes = new TextEncoder().encode(`${user}:${password}`);
  authorization = user ? 'Basic ' + btoa(String.fromCharCode(...bytes)) : '';
}

export async function api<T = void>(method: string, path: string, body?: unknown): Promise<T> {
  if (!environment.live) return demo(method, path, body) as T;
  const headers: Record<string, string> = {};
  if (body) headers['Content-Type'] = body instanceof Blob ? 'application/octet-stream' : 'application/json';
  if (authorization && path.startsWith('/api/admin')) headers['Authorization'] = authorization;
  if(token && path.startsWith('/api/admin')) headers['X-Studio']=token;
  const res = await fetch(path, { method, headers, body: body instanceof Blob ? body : body ? JSON.stringify(body) : undefined });
  if (!res.ok) throw new ApiError(res.status);
  return (res.status === 204 ? undefined : await res.json()) as T;
}

/* In-memory sample data for the demonstration build. Nothing is saved or sent. */
const signUp = (id: number, name: string, offer: string, batch: string | null, status: SignUp['status']): SignUp => ({
  id, name, offer, batch, status, kind: batch ? 'challenge' : 'interest',
  phone: '+91 90000 0000' + id, email: null, createdAt: `2026-12-2${id}T10:00:00+05:30`,
});
const db = {
  classes: CLASSES.map((c, i): ClassSlot => ({ ...c, id: i + 1 })),
  signUps: [
    signUp(5, 'Sample Student A', 'challenge', 'am', 'new'),
    signUp(4, 'Sample Student B', 'Yoga Foundations', null, 'new'),
    signUp(3, 'Sample Student C', 'challenge', 'pm', 'contacted'),
  ],
  capacity: { am: 30, pm: 30 } as Record<string, number>,
};

function demo(method: string, path: string, body: unknown): unknown {
  const [, resource, key] = /^\/api(?:\/admin)?\/([a-z]+)(?:\/(\w+))?/.exec(path)!;
  if (resource === 'products') return PROGRAMMES.filter((p) => !p.unit && p.format !== 'Private live').map((p) => ({ slug: p.slug, name: p.name, price: p.price * 100 }));
  if (resource === 'payments') return { keyId: 'demo', orderId: 'order_DEMO', amount: 0 };
  if (resource === 'orders') return [{ orderId: 'order_DEMO1', slug: 'mindful-reset', amount: 79900, name: 'Sample Student D', phone: '+91 90000 00006', status: 'paid', createdAt: '2026-12-24T10:00:00+05:30' }];
  if (resource === 'classes') {
    if (method === 'GET') return [...db.classes].sort((a, b) => a.day - b.day || a.time.localeCompare(b.time));
    if (method === 'DELETE') db.classes = db.classes.filter((c) => c.id !== +key);
    else {
      const id = key ? +key : Math.max(0, ...db.classes.map((c) => c.id!)) + 1;
      db.classes = [...db.classes.filter((c) => c.id !== id), { ...(body as ClassSlot), id }];
    }
  } else if (resource === 'registrations') {
    if (method === 'GET') return db.signUps.map((s) => ({ ...s }));
    if (method === 'DELETE') db.signUps = db.signUps.filter((s) => s.id !== +key);
    else db.signUps = db.signUps.map((s) => (s.id === +key ? { ...s, ...(body as Partial<SignUp>) } : s));
  } else if (resource === 'batches') {
    if (method === 'PUT') db.capacity[key] = (body as Seats).capacity;
    else return Object.entries(db.capacity).map(([id, capacity]) => ({ id, capacity, taken: db.signUps.filter((s) => s.batch === id).length }));
  }
  return undefined;
}

/** Quotes a CSV value and stops spreadsheets from running it as a formula. */
export function csvCell(value: string | null) {
  let v = value ?? '';
  if (/^[=+\-@\t\r]/.test(v)) v = "'" + v;
  return `"${v.replace(/"/g, '""')}"`;
}
