// Split of the application: a bill in whole cents that add up to exactly the
// total. Cents that are left over are spread from the front, starting with the
// one who divides it.

const cents = (amount) => Math.round(amount * 100);

export function divide(total, people, sharing) {
  const parts = people.length + (sharing ? 1 : 0);
  const whole = cents(total);
  const amounts = Array.from({ length: parts },
    (_, part) => (Math.floor(whole / parts) + (part < whole % parts ? 1 : 0)) / 100);
  const own = sharing ? amounts.shift() : null;
  return {
    own,
    shares: people.map((person, i) => ({ person, amount: amounts[i] })),
    requested: amounts.reduce((sum, amount) => sum + cents(amount), 0) / 100,
  };
}
