/**
 * The single white-label file. Replace these values to launch a new creator.
 * Everything here is DEMONSTRATION data.
 */
export interface Programme {
  slug: string;
  name: string;
  short: string;
  level: string;
  duration: string;
  format: string;
  language: string;
  price: number;
  unit: string;
  tags: string[];
  art: Scene;
  photo?: string;
  learn: string[];
  curriculum: string[];
  suits: string;
  equipment: string;
  schedule: string;
}
export type Scene = 'sit' | 'stretch' | 'breathe' | 'pair' | 'leaf' | 'sun';

export const BRAND = {
  demo: true, logo:'', headline:'A little more', emphasis:'space to breathe.',
  name: 'AĀRA',
  fullName: 'AĀRA Wellness',
  instructor: 'Anaya Mehra',
  firstName: 'Anaya',
  tagline: 'Move gently. Breathe deeply. Live fully.',
  languages: 'English and Hindi',
  /** Set to licensed image paths (e.g. 'photos/hero.avif') to replace the line art. */
  photos: {
    hero: 'photos/hero.webp', heroSmall: 'photos/hero-small.webp',
    portrait: 'photos/portrait.webp', challenge: 'photos/challenge.webp', finale: 'photos/finale.webp',
  },
  social: { instagram: '', youtube: '', whatsapp: '', email: '' },
  challenge: {
    start: '2027-01-11',
    startLabel: 'Monday, 11 January 2027',
    minutes: 30,
    batches: [
      { id: 'am', label: '7:00 AM IST', hour: 7 },
      { id: 'pm', label: '6:30 PM IST', hour: 18, minute: 30 },
    ],
  },
};

export const NEEDS = [
  { id: 'move', label: 'Move more freely', art: 'stretch' as Scene, photo: 'photos/move-with-ease.webp' },
  { id: 'calm', label: 'Find a moment of calm', art: 'leaf' as Scene, photo: 'photos/everyday-wellness.webp' },
  { id: 'strength', label: 'Build gentle strength', art: 'pair' as Scene, photo: 'photos/personal-coaching.webp' },
  { id: 'begin', label: 'Begin my yoga journey', art: 'sit' as Scene, photo: 'photos/yoga-foundations.webp' },
  { id: 'morning', label: 'Create a morning routine', art: 'sun' as Scene, photo: 'photos/morning-ritual.webp' },
  { id: 'mindful', label: 'Practise mindfulness', art: 'breathe' as Scene, photo: 'photos/mindful-reset.webp' },
];

export const PROGRAMMES: Programme[] = [
  {
    photo: 'photos/morning-ritual.webp',
    slug: 'morning-ritual', name: 'The Morning Ritual', short: 'Live group yoga to begin the day with intention.',
    level: 'All levels', duration: '45 min classes', format: 'Live', language: 'English, Hindi', price: 999, unit: '/month',
    tags: ['morning', 'move'], art: 'sun',
    learn: ['A repeatable morning sequence', 'Moving with the breath', 'Options for every body'],
    curriculum: ['Arrive and breathe', 'Sun salutations at your pace', 'Standing flow', 'Rest'],
    suits: 'Anyone who wants a steady morning habit.', equipment: 'A mat and a little floor space.', schedule: 'Mon, Wed, Fri · 7:00 AM IST',
  },
  {
    photo: 'photos/move-with-ease.webp',
    slug: 'move-with-ease', name: 'Move With Ease', short: 'A 21-day journey through comfortable mobility.',
    level: 'Beginner', duration: '21 days', format: 'Live', language: 'English, Hindi', price: 1499, unit: '',
    tags: ['move'], art: 'stretch',
    learn: ['Gentle joint mobility', 'Listening to your range', 'Using props for support'],
    curriculum: ['Week 1: Neck, shoulders and spine', 'Week 2: Hips and legs', 'Week 3: Flowing it together'],
    suits: 'People who sit for long hours and want to move more.', equipment: 'Mat, two cushions, a strap or dupatta.', schedule: 'Tue, Thu, Sat · 7:00 AM IST',
  },
  {
    photo: 'photos/mindful-reset.webp',
    slug: 'mindful-reset', name: 'The Mindful Reset', short: 'Fourteen days of guided meditation and breath.',
    level: 'All levels', duration: '14 days', format: 'Live', language: 'English', price: 799, unit: '',
    tags: ['calm', 'mindful'], art: 'breathe',
    learn: ['Simple seated practice', 'Breath awareness', 'Short pauses for busy days'],
    curriculum: ['Days 1–4: Noticing', 'Days 5–9: Breathing', 'Days 10–14: Making it yours'],
    suits: 'Anyone wanting a quieter part of the day.', equipment: 'A chair or cushion.', schedule: 'Daily · 9:00 PM IST',
  },
  {
    photo: 'photos/personal-coaching.webp',
    slug: 'personal-coaching', name: 'Personal Yoga Coaching', short: 'One-to-one sessions shaped around your practice.',
    level: 'All levels', duration: '60 min', format: 'Private live', language: 'English, Hindi', price: 1999, unit: '/session',
    tags: ['strength', 'begin'], art: 'pair',
    learn: ['A personal practice plan', 'Individual alignment cues', 'Progress at your pace'],
    curriculum: ['Conversation and goals', 'Guided practice', 'Your take-home sequence'],
    suits: 'Students who prefer individual attention.', equipment: 'A mat.', schedule: 'By appointment',
  },
  {
    photo: 'photos/yoga-foundations.webp',
    slug: 'yoga-foundations', name: 'Yoga Foundations', short: 'A recorded beginner course you can follow anytime.',
    level: 'Beginner', duration: '12 lessons', format: 'Recorded', language: 'English', price: 1299, unit: '',
    tags: ['begin', 'strength'], art: 'sit',
    learn: ['Core postures', 'Safe transitions', 'Building a home routine'],
    curriculum: ['Foundations of breath', 'Standing postures', 'Seated postures', 'Your first full flow'],
    suits: 'Complete beginners.', equipment: 'A mat and a cushion.', schedule: 'Self-paced',
  },
  {
    photo: 'photos/everyday-wellness.webp',
    slug: 'everyday-wellness', name: 'Everyday Wellness', short: 'Classes, recordings and community in one membership.',
    level: 'All levels', duration: 'Monthly', format: 'Live + recorded', language: 'English, Hindi', price: 1999, unit: '/month',
    tags: ['morning', 'calm', 'strength'], art: 'leaf',
    learn: ['A varied weekly practice', 'Monthly workshops', 'Practising with others'],
    curriculum: ['Flow', 'Mobility', 'Strength', 'Breath and rest'],
    suits: 'Regular practitioners.', equipment: 'A mat.', schedule: 'Six days a week',
  },
];

export const PLANS = [
  { name: 'Essential', monthly: 999, items: ['Live group sessions', 'Basic recorded library', 'Community access'] },
  { name: 'Signature', monthly: 1999, featured: true, items: ['Expanded live sessions', 'Full recorded library', 'Monthly workshops', 'Progress tracking'] },
  { name: 'Private', monthly: 4999, items: ['Personal consultations', 'Private sessions per plan', 'Individual practice schedule', 'Priority support'] },
];
export const BILLING = [
  { id: 'm', label: 'Monthly', months: 1, off: 0 },
  { id: 'q', label: 'Quarterly', months: 3, off: 0.08 },
  { id: 'y', label: 'Annual', months: 12, off: 0.17 },
];

/** day: 1 = Monday … 7 = Sunday. Times are IST. */
export const CLASSES = [
  ...[1, 3, 5].map((day) => ({ day, time: '07:00', name: 'Morning Flow', min: 45, level: 'All levels' })),
  ...[2, 4, 6].map((day) => ({ day, time: '07:00', name: 'Move With Ease', min: 40, level: 'Beginner' })),
  ...[1, 2, 3, 4, 5].map((day) => ({ day, time: '18:30', name: 'Gentle Strength', min: 45, level: 'All levels' })),
  { day: 7, time: '08:00', name: 'Slow Sunday', min: 60, level: 'All levels' },
];

export const STORIES = [
  { quote: 'The classes feel unhurried. I finally have a morning that is mine.', who: 'Priya S.', programme: 'The Morning Ritual' },
  { quote: 'I started as a complete beginner and never felt rushed.', who: 'Rohan K.', programme: 'Yoga Foundations' },
  { quote: 'Short, simple breathing practices that fit between meetings.', who: 'Meera D.', programme: 'The Mindful Reset' },
];

export const FAQS = [
  ['Can complete beginners join?', 'Yes. Every class offers easier options, and Yoga Foundations starts from the very beginning.'],
  ['What equipment do I need?', 'A mat and comfortable clothing. A cushion or strap is helpful.'],
  ['How do I join a live class?', 'For dated reservations, open your student space 15 minutes before class to see the join button.'],
  ['Are recordings available?', 'Recordings depend on your programme or membership.'],
  ['What happens if I miss a class?', 'Join another batch or watch the recording if your plan includes it.'],
  ['Can I change my batch?', 'Yes, subject to seats in the other batch.'],
  ['How do payments work?', 'Some programmes can be bought on their programme page through Razorpay. For others, send an enquiry.'],
  ['What is the refund policy?', 'See the Refund Policy linked in the footer. The demo text must be replaced before launch.'],
  ['Can I cancel my membership?', 'Contact the instructor about changes. Submitting an enquiry does not start a subscription.'],
];

export const inr = (n: number) => '₹' + Math.round(n).toLocaleString('en-IN');
