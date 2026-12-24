import type { Product } from './types';

type Seed = [
  title: string,
  genre: string,
  platform: string,
  priceCents: number,
  stock: number,
  releasedOn: string,
  summary: string,
  description: string,
];

/** Invented games for the demo. Any resemblance to a real title is accidental. */
const SEEDS: Seed[] = [
  ['The Salt Cartographer', 'Adventure', 'Desktop', 2400, 38, '2026-09-18',
    'Chart a drying sea before the last ferry stops running.',
    'The water is leaving and nobody at the harbor office will say why. Sail, walk and eventually drive across a seabed that changes between visits, and sell your maps to the people who still believe the tide is coming back.'],
  ['Moth Parliament', 'Strategy', 'Desktop', 1950, 22, '2026-08-02',
    'Win the vote of every lamp in the city, one nocturnal faction at a time.',
    'A turn-based game of night-time politics. Court the streetlight bloc, bribe the porch-lamp independents, and keep the sun out of the constitution for one more session.'],
  ['Eleven Quiet Floors', 'Horror', 'Console', 2900, 12, '2026-10-10',
    'An elevator, a night shift and one floor that should not be there.',
    'You repair the elevator in a building that has eleven floors on paper and twelve buttons in the car. No monsters on a timer, no jump scares on a loop. Only a very long shift and the sound of someone else riding up.'],
  ['Tin Harvest', 'Simulation', 'Handheld', 1499, 64, '2026-03-21',
    'Run a canning co-op on a farm that only grows metal.',
    'Plant, tend and solder. Keep your neighbors in the co-op happy, keep the rust out of the orchard, and work out what exactly the old farmer buried under the north field.'],
  ['Postmaster of Venus', 'Simulation', 'Desktop', 1700, 9, '2025-11-14',
    'Keep the mail moving through acid clouds and workplace politics.',
    'Route airships, promote the wrong people and answer angry letters from the Martian consulate. A management game about the last public service left on a planet that wants you dead.'],
  ['Gravel Saints', 'Racing', 'Console', 3400, 27, '2026-06-06',
    'Rally through pilgrimage roads with a co-driver who only speaks in hymns.',
    'Point-to-point rally racing on roads older than the cars. Your co-driver sings the pace notes, the crowds throw flowers on the hairpins, and every shrine you pass offers one upgrade and one curse.'],
  ['Neon Abacus', 'Puzzle', 'Handheld', 999, 120, '2025-07-30',
    'Count, carry and short-circuit your way through 300 bead puzzles.',
    'A puzzle game built on one wire frame and a growing pile of rules. It starts with simple sums and ends with beads that remember what you did last level.'],
  ['Ghost Ferry Timetable', 'Adventure', 'Console', 2100, 3, '2026-04-25',
    'Ferry the departed on time. They are very particular about it.',
    'Every passenger has a connection to make and an unfinished argument to settle. Keep the boat on schedule, read the room, and decide when the timetable matters less than the conversation.'],
  ['Copper Tide', 'Strategy', 'Desktop', 2750, 0, '2026-02-12',
    'Naval tactics where the tide table is your strongest weapon.',
    'Small fleets, shallow water and a moon that does not take sides. Strand the enemy on a sandbar at low tide, or lose your flagship by misreading a single line of the almanac.'],
  ['Borrowed Thunder', 'RPG', 'Console', 3100, 18, '2026-07-19',
    'Storm gods lend out their powers. The late fees are brutal.',
    'Take out a loan from the sky and spend it on lightning. A party RPG where every spell has an interest rate, and the final boss is whichever god you owe the most.'],
  ['A Kingdom of Small Repairs', 'RPG', 'Handheld', 3200, 41, '2026-05-15',
    'A cosy quest to fix every hinge, bridge and friendship in the realm.',
    'The war ended long before you arrived. Your job is everything after. Walk from village to village with a toolbox, and learn that some things stay fixed only if you visit them again.'],
  ['Velvet Static', 'Rhythm', 'Console', 1800, 16, '2026-01-30',
    'Tune a dying radio station back to life, one broadcast at a time.',
    'Ride the dial through soul, shipping forecasts and late-night call-ins. Every song you land brings one more listener back and one more voice to the phone lines.'],
  ['Orbital Laundromat', 'Simulation', 'Desktop', 1200, 55, '2025-12-05',
    'Socks in zero gravity. A small business story.',
    'Inherit a failing laundromat on a transfer station. Fix the machines, befriend the regulars and find out why the cargo crews keep paying in unmarked coolant.'],
  ['Hollow Meridian', 'Adventure', 'Console', 3900, 6, '2026-10-30',
    'Map a buried observatory that rotates whenever you are not looking.',
    'Explore a vast underground telescope with a pencil, a lantern and no minimap. Rooms move with the hours, so the map you draw at dawn lies to you by dusk.'],
  ['The Last Bus to Anywhere', 'Adventure', 'Handheld', 1100, 33, '2025-09-09',
    'A narrative road trip with nine strangers and one unreliable driver.',
    'Choose who to sit next to and which stories to believe. There are forty stops, not enough time for all of them, and a driver who claims to know a shortcut.'],
  ['Fennel & Fuse', 'Puzzle', 'Console', 1500, 48, '2026-02-28',
    'Two-player kitchen demolition puzzles. Someone has to read the recipe.',
    'One player has the recipe and the other has the detonator. Cook your way through forty increasingly unsafe kitchens, and keep talking to each other.'],
  ['Dust Choir', 'Roguelike', 'Desktop', 1650, 73, '2026-08-22',
    'Every run, your fallen heroes join the chorus and change the song.',
    'Descend through a singing desert, and die often. Every lost hero adds a voice to the soundtrack, and each voice changes which doors will open for the next one.'],
  ['Glasshouse Derby', 'Racing', 'Handheld', 1300, 2, '2026-03-03',
    'Micro-cars, giant greenhouses and a very nervous gardener.',
    'Palm-sized racers on tracks built between the orchids. Mind the sprinklers, draft behind the snails and try not to break anything else this week.'],
  ['Minor Arcana Motors', 'Roguelike', 'Desktop', 2200, 19, '2026-09-01',
    'Build a deck, tune an engine and outrun your fortune.',
    'Each card is a car part and a prophecy. Bolt together a machine from the suits you are dealt, then drive it across a country that has already read your future.'],
  ['Understudy of the Deep', 'Horror', 'Desktop', 2300, 14, '2026-10-02',
    'A submarine theatre troupe must go on. Something below knows every line.',
    'Learn the play, keep the hull sealed and hold the crew together through a nine-night run at crush depth. The audience outside the portholes is getting closer to the stage.'],
  ['Paper Comet', 'Puzzle', 'Handheld', 800, 10, '2025-05-20',
    'Fold the night sky into new constellations.',
    'A short folding puzzle game, currently withdrawn from sale while the star charts get corrected.'],
];

function slugify(title: string): string {
  return title
    .toLowerCase()
    .replace(/&/g, 'and')
    .replace(/[^a-z0-9]+/g, '-')
    .replace(/^-|-$/g, '');
}

export function seedProducts(): Product[] {
  return SEEDS.map(([title, genre, platform, priceCents, stock, releasedOn, summary, description], index) => ({
    id: `p-${String(index + 1).padStart(3, '0')}`,
    slug: slugify(title),
    title,
    summary,
    description,
    genre,
    platform,
    priceCents,
    currency: 'USD',
    version: 0,
    stock,
    coverUrl: `/covers/game-${String(index + 1).padStart(2, '0')}.svg`,
    active: title !== 'Paper Comet',
    releasedOn,
  }));
}
