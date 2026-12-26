import { CLASSES, PROGRAMMES, Programme } from './brand';

/** Transparent tag match: first programme listing the tag first wins. No medical inference. */
export function recommend(need: string): Programme {
  return (
    PROGRAMMES.find((p) => p.tags[0] === need) ??
    PROGRAMMES.find((p) => p.tags.includes(need)) ??
    PROGRAMMES[0]
  );
}

const IST = 330 * 60_000;

/** Next class after `now`, evaluated in IST whatever the visitor's time zone. */
export function nextClass(now: Date, classes: typeof CLASSES = CLASSES) {
  const ist = new Date(now.getTime() + IST);
  for (let ahead = 0; ahead <= 7; ahead++) {
    const d = new Date(ist.getTime() + ahead * 86_400_000);
    const day = d.getUTCDay() || 7;
    const found = classes.filter((c) => c.day === day)
      .sort((a, b) => a.time.localeCompare(b.time))
      .find((c) => {
        const [h, m] = c.time.split(':').map(Number);
        return ahead > 0 || h * 60 + m > ist.getUTCHours() * 60 + ist.getUTCMinutes();
      });
    if (found) {
      const when = ahead === 0 ? 'Today' : ahead === 1 ? 'Tomorrow' : d.toLocaleDateString('en-IN', { weekday: 'long', timeZone: 'UTC' });
      return { ...found, when };
    }
  }
  return null;
}

/** 14-day calendar invite for a batch given in IST. */
export function challengeIcs(start: string, hour: number, minute: number, minutes: number, title: string) {
  const [y, mo, d] = start.split('-').map(Number);
  const begin = Date.UTC(y, mo - 1, d, hour, minute) - IST;
  const stamp = (t: number) => new Date(t).toISOString().replace(/[-:]|\.\d{3}/g, '');
  return [
    'BEGIN:VCALENDAR', 'VERSION:2.0', 'PRODID:-//Neelastack//Wellness//EN', 'BEGIN:VEVENT',
    `UID:challenge-${start}-${hour}${minute}@demo`, `DTSTAMP:${stamp(begin)}`, `DTSTART:${stamp(begin)}`,
    `DTEND:${stamp(begin + minutes * 60_000)}`, 'RRULE:FREQ=DAILY;COUNT=14', `SUMMARY:${title} (Demo)`,
    'END:VEVENT', 'END:VCALENDAR',
  ].join('\r\n');
}
