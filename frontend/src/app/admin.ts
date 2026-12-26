import { Refund } from './refund';
import { Manage } from './manage';
import { Component, computed, inject, signal } from '@angular/core';
import { FormBuilder, ReactiveFormsModule, Validators } from '@angular/forms';
import { RouterLink } from '@angular/router';
import { environment } from '../environments/environment';
import { ApiError, ClassSlot, Purchase, Seats, SignUp, api, csvCell, setLogin } from './api';
import { BRAND } from './brand';

@Component({
  selector: 'app-admin',
  imports: [Refund, Manage, ReactiveFormsModule, RouterLink],
  templateUrl: './admin.html',
})
export class Admin {
  protected readonly brand = BRAND;
  protected readonly live = environment.live;
  protected readonly days = ['Monday', 'Tuesday', 'Wednesday', 'Thursday', 'Friday', 'Saturday', 'Sunday'];
  private fb = inject(FormBuilder).nonNullable;

  protected readonly signedIn = signal(false);
  protected readonly busy = signal(false);
  protected readonly error = signal('');
  protected readonly tab = signal<'signups' | 'classes' | 'seats' | 'payments' | 'practice'>('signups');
  protected readonly signUps = signal<SignUp[]>([]);
  protected readonly classes = signal<ClassSlot[]>([]);
  protected readonly seats = signal<Seats[]>([]);
  protected readonly orders = signal<Purchase[]>([]);
  protected readonly collected = computed(()=>this.orders().reduce((sum,o)=>
    sum+(o.status==='pending'?0:o.amount-(o.refunded??0)),0)/100);
  protected readonly search = signal('');
  protected readonly shown = computed(() => {
    const q = this.search().trim().toLowerCase();
    return this.signUps().filter((s) => `${s.name} ${s.phone} ${s.offer}`.toLowerCase().includes(q));
  });
  protected readonly fresh = computed(() => this.signUps().filter((s) => s.status === 'new').length);
  /** null = form closed, 0 = adding, otherwise the id being edited. */
  protected readonly editing = signal<number | null>(null);

  protected login = this.fb.group({ user: ['admin', Validators.required], password: ['', Validators.required] });
  protected slot = this.fb.group({
    day: [1], time: ['07:00', Validators.required], name: ['', [Validators.required, Validators.maxLength(80)]],
    min: [45, [Validators.required, Validators.min(10), Validators.max(180)]], level: ['All levels', [Validators.required, Validators.maxLength(30)]],
  });

  protected async signIn() {
    if (this.live) {
      if (this.login.invalid) return this.error.set('Enter your user name and password.');
      setLogin(this.login.value.user!, this.login.value.password!);
    }
    if (await this.run(() => this.load())) {
      this.signedIn.set(true);
      this.login.controls.password.reset();
    }
  }
  protected signOut() {
    setLogin('', '');
    this.signedIn.set(false);
    this.signUps.set([]);
    this.orders.set([]);
  }
  protected refresh() { return this.run(() => this.load()); }

  private async load() {
    const [signUps, classes, seats, orders] = await Promise.all([
      api<SignUp[]>('GET', '/api/admin/registrations'),
      api<ClassSlot[]>('GET', '/api/classes'),
      api<Seats[]>('GET', '/api/admin/batches'),
      api<Purchase[]>('GET', '/api/admin/orders'),
    ]);
    this.signUps.set(signUps);
    this.classes.set(classes);
    this.seats.set(seats);
    this.orders.set(orders);
  }

  private async run(work: () => Promise<unknown>) {
    this.busy.set(true);
    this.error.set('');
    try {
      await work();
      return true;
    } catch (e) {
      const status = e instanceof ApiError ? e.status : 0;
      this.error.set(
        status === 401 ? 'Wrong user name or password.'
          : status === 429 ? 'Too many attempts. Please wait a minute.'
          : 'That did not work. Check your connection and try again.',
      );
      return false;
    } finally {
      this.busy.set(false);
    }
  }

  private change(method: string, path: string, body?: unknown) {
    return this.run(async () => {
      await api(method, path, body);
      await this.load();
    });
  }

  protected mark(s: SignUp) {
    return this.change('PUT', `/api/admin/registrations/${s.id}`, { status: s.status === 'new' ? 'contacted' : 'new' });
  }
  protected erase(s: SignUp) {
    if (confirm(`Delete ${s.name}'s details? This cannot be undone.`)) void this.change('DELETE', `/api/admin/registrations/${s.id}`);
  }
  protected whatsapp(phone: string) { return 'https://wa.me/' + phone.replace(/\D/g, ''); }
  protected batchLabel(id: string | null) { return BRAND.challenge.batches.find((b) => b.id === id)?.label ?? ''; }

  protected edit(c?: ClassSlot) {
    this.slot.reset(c ? { day: c.day, time: c.time, name: c.name, min: c.min, level: c.level } : undefined);
    this.editing.set(c?.id ?? 0);
  }
  protected async save() {
    this.slot.markAllAsTouched();
    if (this.slot.invalid) return this.error.set('Fill in every field. Minutes must be between 10 and 180.');
    const id = this.editing();
    const body = { ...this.slot.getRawValue(), day: Number(this.slot.value.day) };
    if (await this.change(id ? 'PUT' : 'POST', '/api/admin/classes' + (id ? '/' + id : ''), body)) this.editing.set(null);
  }
  protected remove(c: ClassSlot) {
    if (confirm(`Remove ${c.name} on ${this.days[c.day - 1]}?`)) void this.change('DELETE', `/api/admin/classes/${c.id}`);
  }

  protected setSeats(b: Seats, value: string) {
    const capacity = Number(value);
    if (!value || !Number.isInteger(capacity) || capacity < 0 || capacity > 1000) return this.error.set('Seats must be between 0 and 1000.');
    return this.change('PUT', `/api/admin/batches/${b.id}`, { capacity });
  }

  protected exportCsv() {
    const rows = this.signUps().map((s) => [s.createdAt, s.offer, s.batch, s.name, s.phone, s.email, s.status].map(csvCell).join(','));
    const url = URL.createObjectURL(new Blob(['\ufeffcreated,offer,batch,name,phone,email,status\r\n' + rows.join('\r\n')], { type: 'text/csv' }));
    const a = Object.assign(document.createElement('a'), { href: url, download: 'sign-ups.csv' });
    a.click();
    setTimeout(() => URL.revokeObjectURL(url), 1000);
  }
}
