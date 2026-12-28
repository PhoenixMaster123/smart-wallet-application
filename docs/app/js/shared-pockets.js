// SharedPocketService of the application: lets others save in somebody's pocket.
// What they add belongs to its owner, who is the only one to take it out, but
// they get back what is left of it when the pocket is closed.

import {
  canReceive, charge, nowIso, payInto, persist, personNamed, rows, uuid, walletsOf,
} from './store.js?v=2.33.0';
import {
  hasMoney, isGone, isInvited, isJoined, membersOf, ownerOf, personOf,
} from './pocket-members.js?v=2.33.0';
import { giveBack, pocketsOf, purpose, putIn, walletOf } from './pockets.js?v=2.33.0';
import { invitationLink, markLinkAsRead, tell } from './notifications.js?v=2.33.0';
import { said, t } from './texts.js?v=2.33.0';

const PEOPLE_PER_POCKET = 10;

const NO_INVITATION = { error: t('This invitation is no longer open.') };
const NOT_IN_IT = { error: t('You are not in this pocket.') };

const cents = (amount) => Math.round(amount * 100);
const pocketOf = ({ pocketId }) => rows('pockets').find(({ id }) => id === pocketId);
const withPocket = (member) => ({ member, pocket: pocketOf(member) });
const membershipsOf = (person) => rows('members').filter(({ personId }) => personId === person.id);
const membership = (person, pocketId) => membershipsOf(person).find((member) => member.pocketId === pocketId);

/** What this person can join: { member, pocket }. */
export const invitationsOf = (person) => membershipsOf(person).filter(isInvited).map(withPocket);

/** The pockets of others that this person saves in. */
export const joinedBy = (person) => membershipsOf(person).filter(isJoined).map(withPocket);

/** Where there is still money of this person, also if they have left. */
export const withMoneyOf = (person) => membershipsOf(person).filter(hasMoney).map(withPocket);

/** Whether others can add something at the moment. */
export const isOpen = (pocket) => canReceive(walletOf(pocket));

/** Its owner is told what the others do. */
function tellOwner(member, kind, title, detail = null) {
  tell(pocketOf(member).ownerId, kind, `${member.id}-${nowIso()}`, { title, detail, link: 'pockets.html' });
}

/** Whoever has added something stays on the list, or it would no longer add up. */
function end(member) {
  if (member.added === 0) {
    rows('members').splice(rows('members').indexOf(member), 1);
  } else {
    member.status = 'LEFT';
  }
}

/** There is nothing left to do about it, so it should not count as unread. */
const closeInvitation = (member) => markLinkAsRead(member.personId, invitationLink(member));

export function invite(owner, pocketId, username) {
  const refused = (error) => ({ field: 'username', error });
  const pocket = pocketsOf(owner).find(({ id }) => id === pocketId);
  const { user: person, ...problem } = personNamed(username, 'username');
  if (!person) {
    return problem;
  }
  if (person.id === owner.id) {
    return refused(t("This is your own username. Enter somebody else's."));
  }

  const members = membersOf(pocket);
  const known = members.find(({ personId }) => personId === person.id);
  if (known && !isGone(known)) {
    return refused(isInvited(known) ? t('%s is already invited.', person.username) : t('%s already saves with you.', person.username));
  }
  if (members.filter((member) => !isGone(member)).length >= PEOPLE_PER_POCKET - 1) {
    return refused(t('Ten people can save in one pocket at most.'));
  }
  if (members.length === 0) {
    // Nobody who comes now has to know what was taken out before
    pocket.takenOut = 0;
  }

  const member = known ?? {
    id: uuid(), pocketId, personId: person.id, added: 0, remaining: 0, createdOn: nowIso(),
  };
  Object.assign(member, { status: 'INVITED', invitedOn: nowIso() });
  if (!known) {
    rows('members').push(member);
  }
  persist();
  return { person, pocket };
}

export function join(person, pocketId) {
  const member = membership(person, pocketId);
  if (!member || isGone(member)) {
    return NO_INVITATION;
  }
  const pocket = pocketOf(member);
  if (isInvited(member)) {
    member.status = 'JOINED';
    closeInvitation(member);
    tellOwner(member, 'POCKET_JOINED', said('%s saves for %s with you now', person.username, pocket.name));
  }
  persist();
  return { pocket, owner: ownerOf(pocket) };
}

export function declineInvitation(person, pocketId) {
  const member = membership(person, pocketId);
  if (!member || !isInvited(member)) {
    return NO_INVITATION;
  }
  const pocket = pocketOf(member);
  closeInvitation(member);
  tellOwner(member, 'POCKET_DECLINED', said('%s declined your invitation to %s', person.username, pocket.name));
  end(member);
  persist();
  return { pocket };
}

/** What they have added stays in the pocket. */
export function leave(person, pocketId) {
  const member = membership(person, pocketId);
  if (!member || !isJoined(member)) {
    return NOT_IN_IT;
  }
  const pocket = pocketOf(member);
  tellOwner(member, 'POCKET_LEFT', said('%s no longer saves for %s', person.username, pocket.name), hasMoney(member)
    ? said('%s of theirs is still in it. They get it back when you close it.', { amount: member.remaining, currency: walletOf(pocket).currency })
    : null);
  end(member);
  persist();
  return { pocket };
}

/**
 * Withdraws an invitation, or gives somebody back what is left of theirs, also
 * if they have left before. Returns the member as they were until then.
 */
export function removeMember(owner, pocketId, memberId) {
  const pocket = pocketsOf(owner).find(({ id }) => id === pocketId);
  const member = membersOf(pocket).find(({ id }) => id === memberId);
  const before = { ...member };
  if (isInvited(member)) {
    closeInvitation(member);
  } else {
    const error = giveBack(member);
    if (error) {
      return { error };
    }
  }
  end(member);
  persist();
  return { member: before, person: personOf(before), pocket };
}

/** Sends money to the owner, who puts it into the pocket at once. So it counts for nobody else. */
export function contribute(person, pocketId, { amount, wallet }) {
  const member = membership(person, pocketId);
  if (!member || !isJoined(member)) {
    return NOT_IN_IT;
  }
  const pocket = pocketOf(member);
  if (!isOpen(pocket)) {
    return { error: t('Nothing can be added to %s at the moment.', pocket.name) };
  }
  if (walletsOf(person.id).find(({ id }) => id === wallet).sharedOn) {
    // What is left of it goes back to this person, not to both
    return { field: 'wallet', error: t('What you save is yours alone. Choose a wallet of your own.') };
  }
  const payment = payInto(ownerOf(pocket), walletOf(pocket), amount, person, wallet, pocket.name);
  if (payment.error) {
    return payment;
  }
  charge(ownerOf(pocket), pocket.walletId, amount, purpose(pocket, 'To'));
  member.added = (cents(member.added) + cents(amount)) / 100;
  member.remaining = (cents(member.remaining) + cents(amount)) / 100;
  putIn(pocket, amount);
  persist();
  return { pocket };
}

/**
 * For somebody who closes their account. What is still theirs in the pockets of
 * others belongs to the owners from then on, because nobody could send it to
 * them any more.
 */
export function leaveAll(person) {
  membershipsOf(person).forEach((member) => {
    member.remaining = 0;
    end(member);
  });
}
