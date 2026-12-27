// Debts of the application: who has to pay whom so that everybody is even, with
// as few payments as possible.
//
// If some people are even among themselves, they need not pay the others. Such a
// part of n people takes n - 1 payments, so the fewest are left if there are as
// many parts as possible.

/* A set of people is a number: its bits say who is in it. */
const only = (person) => 1 << person;
const isIn = (set, person) => (set & only(person)) !== 0;
const firstOf = (set) => 31 - Math.clz32(set & -set);

/** The first one of the set without whom the rest still falls into as many parts as it can. */
function leastMissed(set, sums, parts) {
  const wanted = sums[set] === 0 ? parts[set] - 1 : parts[set];
  let person = firstOf(set);
  while (!isIn(set, person) || parts[set ^ only(person)] !== wanted) {
    person += 1;
  }
  return person;
}

/** As many parts as possible that are even in themselves. */
function partsOf(balances) {
  const everybody = only(balances.length) - 1;
  const sums = new Array(everybody + 1).fill(0);
  // Into how many even parts each set of people falls at most. Whoever is left over does not count
  const parts = new Array(everybody + 1).fill(0);

  for (let set = 1; set <= everybody; set += 1) {
    const first = firstOf(set);
    sums[set] = sums[set ^ only(first)] + balances[first];
    for (let person = first; person < balances.length; person += 1) {
      if (isIn(set, person)) {
        parts[set] = Math.max(parts[set], parts[set ^ only(person)]);
      }
    }
    if (sums[set] === 0) {
      parts[set] += 1;
    }
  }

  const found = [];
  for (let rest = everybody; rest !== 0;) {
    const before = rest;
    do {
      rest ^= only(leastMissed(rest, sums, parts));
    } while (sums[rest] !== 0);
    found.push(before ^ rest);
  }
  return found;
}

/** Whoever owes the most pays the one who gets the most. That makes one of them even every time. */
function settle(part, people, balances) {
  const members = people.map((_, person) => person).filter((person) => isIn(part, person));
  const debts = [];
  for (;;) {
    const from = members.reduce((most, person) => (balances[person] < balances[most] ? person : most));
    const to = members.reduce((most, person) => (balances[person] > balances[most] ? person : most));
    if (from === to) {
      return debts;
    }
    const amount = Math.min(-balances[from], balances[to]);
    balances[from] += amount;
    balances[to] -= amount;
    debts.push({ from: people[from], to: people[to], amount: amount / 100 });
  }
}

/**
 * The same balances always give the same payments, so nobody sees others than the
 * rest. Everybody has a `balance`: what they get back, or owe if it is negative.
 * Of two who owe the same, the first one pays first.
 */
export function debtsOf(people) {
  const unsettled = people.filter(({ balance }) => balance !== 0);
  const balances = unsettled.map(({ balance }) => Math.round(balance * 100));
  return partsOf(balances).flatMap((part) => settle(part, unsettled, balances));
}
