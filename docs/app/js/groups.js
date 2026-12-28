// GroupService of the application: groups that share their bills, and who is in
// them. Nobody can owe anything before they have joined, and nobody can leave
// before they are even. The last one takes the group with them.

import { nowIso, persist, personNamed, rows, uuid } from './store.js?v=2.33.1';
import { billsIn, groupById, inIt, ownState, personById, settle, stateOf } from './group-book.js?v=2.33.1';
import { debtsOf } from './debts.js?v=2.33.1';
import { endRequestsOf } from './settling.js?v=2.33.1';
import { namesIn } from './requests.js?v=2.33.1';
import { groupInvitationLink, groupPage, markLinkAsRead, tell } from './notifications.js?v=2.33.1';
import { said, t } from './texts.js?v=2.33.1';

const PEOPLE_PER_GROUP = 15;

const NO_INVITATION = { error: t('This invitation is no longer open.') };
const FULL = t('Fifteen people can be in one group at most.');
export const NOT_IN_IT = { error: t('You are not in this group.') };

const membersOf = (person) => rows('groupMembers').filter(({ personId }) => personId === person.id);
const memberIn = (person, groupId) => membersOf(person).find((member) => member.groupId === groupId);

/** The groups that somebody has joined, the newest first, with what they get back or owe there. */
export function groupsOf(person) {
  return membersOf(person).filter(({ joinedOn }) => joinedOn)
    .map(({ groupId }) => groupById(groupId))
    .sort((a, b) => b.createdOn.localeCompare(a.createdOn))
    .map((group) => {
      const state = stateOf(group);
      return { ...group, people: state.people.length, balance: inIt(state, person).balance };
    });
}

/** Those of them that a payment is in, as a bill or because it has settled something. */
export function groupsWith(person, transactionId) {
  return groupsOf(person).filter(({ id }) => billsIn(id).some((bill) => bill.transactionId === transactionId));
}

/** What this person can join: { member, group, inviter }. */
export function groupInvitationsOf(person) {
  return membersOf(person).filter(({ joinedOn }) => !joinedOn)
    .map((member) => ({ member, group: groupById(member.groupId), inviter: personById(member.inviterId) }));
}

/** UserService.getOther: somebody else by their username, or why that is not possible. */
function otherNamed(person, username, field) {
  const { user, ...problem } = personNamed(username, field);
  if (!user) {
    return problem;
  }
  return user.id === person.id ? { field, error: t("This is your own username. Enter somebody else's.") } : { user };
}

function add(group, person, inviter, joinedOn = null) {
  rows('groupMembers').push({
    id: uuid(), groupId: group.id, personId: person.id, inviterId: inviter.id, createdOn: nowIso(), joinedOn,
  });
}

/** Whoever makes a group is in it. The others are invited, all of them or nobody. */
export function createGroup(person, { name, currency, people }) {
  const others = namesIn(people).map((username) => otherNamed(person, username, 'people'));
  const problem = others.find(({ error }) => error);
  if (problem) {
    return problem;
  }
  if (new Set(others.map(({ user }) => user.id)).size < others.length) {
    return { field: 'people', error: t('Enter everybody only once.') };
  }
  if (others.length >= PEOPLE_PER_GROUP) {
    return { field: 'people', error: FULL };
  }

  const group = { id: uuid(), name, currency, createdOn: nowIso() };
  rows('groups').push(group);
  add(group, person, person, nowIso());
  others.forEach(({ user }) => add(group, user, person));
  persist();
  return { group, invited: others.length };
}

export function renameGroup(person, groupId, name) {
  const state = ownState(person, groupId);
  if (!state) {
    return NOT_IN_IT;
  }
  state.group.name = name;
  persist();
  return { group: state.group };
}

/** Everybody in the group can do that. */
export function inviteToGroup(person, groupId, username) {
  const refused = (error) => ({ field: 'username', error });
  const state = ownState(person, groupId);
  if (!state) {
    return NOT_IN_IT;
  }
  const { user, ...problem } = otherNamed(person, username, 'username');
  if (!user) {
    return problem;
  }
  if (inIt(state, user)) {
    return refused(t('%s is already in the group.', user.username));
  }
  if (state.invited.some(({ id }) => id === user.id)) {
    return refused(t('%s is already invited.', user.username));
  }
  if (state.people.length + state.invited.length >= PEOPLE_PER_GROUP) {
    return refused(FULL);
  }
  add(state.group, user, person);
  persist();
  return { user, group: state.group };
}

/** Whoever has left the group since then cannot see it any more, so they are not told either. */
function tellInviter({ id, groupId, inviterId }, kind, title) {
  if (inIt(stateOf(groupById(groupId)), { id: inviterId })) {
    tell(inviterId, kind, `${id}-${nowIso()}`, { title, detail: null, link: groupPage({ groupId }) });
  }
}

/** There is nothing left to do about it, so it should not count as unread. */
const closeInvitation = (member) => markLinkAsRead(member.personId, groupInvitationLink(member));

function remove(member) {
  rows('groupMembers').splice(rows('groupMembers').indexOf(member), 1);
}

export function joinGroup(person, groupId) {
  const member = memberIn(person, groupId);
  if (!member) {
    return NO_INVITATION;
  }
  const group = groupById(groupId);
  if (!member.joinedOn) {
    member.joinedOn = nowIso();
    closeInvitation(member);
    tellInviter(member, 'GROUP_JOINED', said('%s is in %s now', person.username, group.name));
  }
  persist();
  return { group };
}

export function declineGroup(person, groupId) {
  const member = memberIn(person, groupId);
  if (!member || member.joinedOn) {
    return NO_INVITATION;
  }
  const group = groupById(groupId);
  closeInvitation(member);
  tellInviter(member, 'GROUP_DECLINED', said('%s declined your invitation to %s', person.username, group.name));
  remove(member);
  persist();
  return { group };
}

/** Takes an invitation back that is still open. Whoever has joined can only leave by themselves. */
export function withdrawInvitation(person, groupId, memberId) {
  const member = ownState(person, groupId) && rows('groupMembers')
    .find((one) => one.id === memberId && one.groupId === groupId && !one.joinedOn);
  if (!member) {
    return NO_INVITATION;
  }
  closeInvitation(member);
  remove(member);
  persist();
  return { user: personById(member.personId) };
}

/** What they have paid and what was paid for them stays there with their name. */
function takeOut({ group, people }, person) {
  remove(memberIn(person, group.id));
  if (people.some(({ id }) => id !== person.id)) {
    return;
  }
  rows('groupMembers').filter(({ groupId }) => groupId === group.id).forEach((member) => {
    closeInvitation(member);
    remove(member);
  });
  rows('requests').filter(({ settles }) => settles?.groupId === group.id).forEach((request) => { request.settles = null; });
  billsIn(group.id).forEach((bill) => rows('bills').splice(rows('bills').indexOf(bill), 1));
  rows('groups').splice(rows('groups').indexOf(group), 1);
}

export function leaveGroup(person, groupId) {
  const state = ownState(person, groupId);
  if (!state) {
    return NOT_IN_IT;
  }
  const { group } = state;
  if (inIt(state, person).balance !== 0) {
    return { error: t('You can leave %s when you are even with the others.', group.name) };
  }
  endRequestsOf(person, groupId);
  takeOut(state, person);
  persist();
  return { group };
}

/**
 * For somebody who closes their account. Nobody can pay them any more and they
 * will not pay either, so what is not settled is written off.
 */
export function leaveAllGroups(person) {
  membersOf(person).map(({ groupId }) => stateOf(groupById(groupId))).forEach((state) => {
    debtsOf(state.people).filter(({ from, to }) => [from.id, to.id].includes(person.id))
      .forEach((debt) => settle(state.group, debt, 'WRITTEN_OFF', person));
    takeOut(state, person);
  });
}
