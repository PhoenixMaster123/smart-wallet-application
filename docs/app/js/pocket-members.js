// SharedPocket and PocketMember of the application: who saves in a pocket
// besides its owner. All of its money counts as the owner's, and nobody else can
// take it out. But it remembers what came from whom, so everybody gets back what
// is left of theirs when it is closed.

import { rows } from './store.js?v=2.30.0';

const cents = (amount) => Math.round(amount * 100);
const sum = (members, part) => members.reduce((all, member) => all + cents(member[part]), 0);

export const isInvited = ({ status }) => status === 'INVITED';
export const isJoined = ({ status }) => status === 'JOINED';
export const isGone = ({ status }) => status === 'LEFT';
export const hasMoney = ({ remaining }) => remaining > 0;

/** Whether the owner has taken out some of theirs. */
export const isUsed = ({ added, remaining }) => cents(remaining) < cents(added);

export const personOf = ({ personId }) => rows('users').find(({ id }) => id === personId);
export const ownerOf = ({ ownerId }) => rows('users').find(({ id }) => id === ownerId);

/** Everybody but the owner, in the order they were invited. */
export function membersOf(pocket) {
  return rows('members').filter(({ pocketId }) => pocketId === pocket.id);
}

/** Those who get something back when it is closed. */
export const owedBy = (pocket) => membersOf(pocket).filter(hasMoney);

/** What is still in it of the money that others have added. */
export const ofOthers = (pocket) => sum(membersOf(pocket), 'remaining') / 100;

export const ofOwner = (pocket) => (cents(pocket.balance) - cents(ofOthers(pocket))) / 100;

/** What did not come from others, since the pocket is shared. */
export function addedByOwner(pocket) {
  return (cents(pocket.balance) + cents(pocket.takenOut ?? 0) - sum(membersOf(pocket), 'added')) / 100;
}

/**
 * What the owner has put in is used first. If that is not enough, the others
 * share the rest by how much they still have in it, exactly to the cent. Returns
 * those of whose money something was used.
 */
export function takeFrom(pocket, amount) {
  const before = cents(ofOthers(pocket));
  const left = cents(pocket.balance) - cents(amount);
  const after = Math.min(left, before);
  pocket.balance = left / 100;
  pocket.takenOut = (cents(pocket.takenOut ?? 0) + cents(amount)) / 100;

  let sumBefore = 0;
  let sumAfter = 0;
  return owedBy(pocket).filter((member) => {
    // Rounding the sums and not the parts, so what is lost with one of them is there for the next
    const had = cents(member.remaining);
    sumBefore += had;
    const rounded = Number((BigInt(after) * BigInt(sumBefore)) / BigInt(before));
    const remaining = rounded - sumAfter;
    sumAfter = rounded;
    member.remaining = remaining / 100;
    return remaining < had;
  });
}
