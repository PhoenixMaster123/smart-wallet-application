# Smart Wallet Application

A server-rendered wallet service built with Spring Boot. Users hold multiple
currency wallets, share one with somebody, transfer funds to each other, and move
between subscription tiers that are charged against a wallet balance. It speaks
English, German and Bulgarian.

**[Try the demo](https://phoenixmaster123.github.io/smart-wallet-application/app/)**
&middot;
[Documentation](https://phoenixmaster123.github.io/smart-wallet-application/)

The demo is the application's own pages and stylesheets running against sample
data in the browser, so transfers, top-ups and plan changes all work with no
backend behind them. It opens on a couple of months of payments, which is what
the analytics page reads. State lives in `sessionStorage`, and reloading the
page starts the demo over on the login screen.

## Walkthrough

[![Smart Wallet from logging in and sending money to cards, pockets, groups and reports](docs/walkthrough.webp)](https://phoenixmaster123.github.io/smart-wallet-application/walkthrough.mp4)

Everything it can do, in a little over three minutes and without sound. The picture plays by
itself. [The video](https://phoenixmaster123.github.io/smart-wallet-application/walkthrough.mp4) is
sharper, and can be paused.

## Requirements

- JDK 17
- MySQL on `localhost:3306` (the `dev` profile creates the schema on first run)

The Maven wrapper is checked in, so no local Maven install is needed.

## Running

```bash
./mvnw spring-boot:run
```

The app starts on `http://localhost:8080` and seeds the default user configured
in `src/main/resources/application.properties`.

### Without a database

To boot against an in-memory H2 instead — the same thing CI does:

```bash
./mvnw clean package
java -jar target/smart-wallet-application-*.jar \
  --spring.datasource.url='jdbc:h2:mem:local;DB_CLOSE_DELAY=-1' \
  --spring.datasource.driverClassName=org.h2.Driver \
  --spring.datasource.username=sa \
  --spring.datasource.password= \
  --spring.jpa.hibernate.ddl-auto=create-drop
```

### In Docker

Needs only Docker. This starts the app together with its own MySQL:

```bash
docker compose -f src/docker/compose.yaml up --build
```

Set `APP_PORT` if 8080 is taken.

The app is published on `127.0.0.1` only, because on its first start it creates a
demo account (`Vik1234`) with a password anyone can read here. To use another
password, set `DEMO_USER_PASSWORD` **before that first start**. It has no effect
on a database that already holds the account: change the password in the
application then, under Security.

To run only the app against a database you already have, build the image and pass
the connection in:

```bash
docker build -f src/docker/Dockerfile -t smart-wallet .
docker run -p 127.0.0.1:8080:8080 \
  -e DB_URL='jdbc:mysql://host.docker.internal:3306/smart_wallet_app?createDatabaseIfNotExist=true' \
  -e DB_USERNAME=root -e DB_PASSWORD=... smart-wallet
```

### Updating

When a newer version starts, it adds its tables and columns to the database that
is there. It never changes existing ones. Mind that when you add a constant to an
enum:

- Enums with `@JdbcTypeCode(SqlTypes.VARCHAR)` are stored as text and accept it.
- The others, such as `TransactionType` or `SubscriptionType`, are enum columns in
  MySQL. Existing databases need an `alter table` before they accept it.

## Profiles

`dev` is active by default. Deploy with `--spring.profiles.active=prod` and
supply `DB_URL`, `DB_USERNAME` and `DB_PASSWORD` as environment variables.

## Quality gates

```bash
./mvnw checkstyle:check   # style
./mvnw clean verify       # build and test
```

Both run in CI on every push and pull request against `master`. Its jobs run side
by side: the style, the tests in three parts, a smoke test that boots the packaged
jar, and one that builds the Docker image and starts it with MySQL. Checkstyle
rules live in `config/checkstyle/checkstyle.xml`.

## Releasing

Set the new version in `pom.xml`, merge that to `master` and push a tag with the
same number:

```bash
git tag -a v2.0.0 -m "Smart Wallet 2.0.0"
git push origin v2.0.0
```

The release workflow stops if the tag and `pom.xml` disagree. Otherwise it runs
every check of CI again and publishes a GitHub release with the jar.

## Design

The look is defined in four stylesheets in `src/main/resources/static/css`:
`tokens.css` (colours, type and spacing for the light and the dark theme),
`base.css` (elements and controls), `components.css` (the pieces of a page) and
`shell.css` (navigation and frame). A page brings only its content:

```html
<html th:replace="~{fragments/layout :: page('Wallets', 'wallets', ~{::main})}">
```

`fragments/parts.html` holds the pieces that appear on several pages, and
`@format` (`app.web.view.ViewFormat`) writes amounts, names and dates. `.beside` puts
two panels next to each other, such as a form and the latest transfers. On a narrow
screen the second one is below the first.

The widths at which the layout changes are in `rem`, so they grow with the font size that
somebody has chosen in the browser. Larger letters then get the layout of a smaller screen.
The balance of a wallet or a pocket is as large as its card leaves room for. The page tells
the stylesheet with `--length` how many characters it has, because "SEK 12,345.67" needs
more room than "€12.50".

A contrast theme of the system takes every background away. The block for it at the end of
`shell.css` brings back what was drawn with one alone, such as charts, switches and the mark
of what is chosen. Whatever is new and drawn like that belongs there as well.

Somebody on a train can hide all amounts, with the eye beside the balance or in the menu.
The browser keeps that in the cookie `amounts`, so the server never writes them into a page
and none is visible for a moment. A new template has to use the right method for this:

| Method | For | Hidden |
| --- | --- | --- |
| `@format.money`, `euro`, `major`, `minor` | What somebody has, gets or spends | Yes |
| `@format.exact`, `whole` | Prices, examples, and what somebody has just typed and is about to confirm | No |
| `@format.text` | What was written earlier, with amounts in it, like a notification | Yes |

A downloaded CSV file has the real amounts.

Most forms open in a dialog on the page they belong to. `fragments/forms.html` has
their fields. `app.web.DialogForms` handles what they send: it redirects back to
the page, which then shows what was done or opens the dialog again with the
problem at its field.

Browsers keep stylesheets, scripts, fonts and icons for a year, because their
addresses change with their content: `@{/css/base.css}` in a template becomes
`/css/base-<hash>.css`, and `url(...)` in a stylesheet works the same way. An address
that is written in any other way would show the old file after a change.

The demo in `docs/app` uses copies of the stylesheets, scripts, fonts and icons.
A test fails when a copy is out of date and says which file to copy. A script draws the
demo's pages. It stands in the head with `blocking="render"`, because the browser would
show an empty page first otherwise.

`static/manifest.webmanifest` lets a browser install the application on a phone or a
computer: with its own icon, without the bars of the browser, and with shortcuts to
sending, requesting and exchanging money. Whoever is not logged in gets there after the
login. The menu has an entry "Install app" while the browser offers it, which needs
HTTPS or `localhost`. Browsers keep the icons for a year, and the manifest names them
without a version, so an icon that changes needs a new name. There is no service worker,
because a wallet without a connection could only show balances that are out of date.

Fonts: [Onest](https://github.com/googlefonts/onest) and
[Unbounded](https://github.com/googlefonts/unbounded), both under the SIL Open Font
License in `static/fonts`. Icons: [Lucide](https://lucide.dev), ISC License in
`static/images`.

## Languages

Everybody reads the application in the language that they have chosen in their profile, or
else in the first one of their browser that it knows: English, German or Bulgarian. Amounts,
dates and plurals follow it. A field for an amount has "12,50" in it then, and takes "12.50"
as well. What people have named or written themselves stays as it is, and notifications from
before the update to this version stay in English.

A text is known by its English words, so they stay where they are used. The words of the other
languages are in `src/main/resources/texts`, in one file for each.

| What | How |
| --- | --- |
| Between the tags of a template, and in `aria-label`, `placeholder`, `title`, `alt` and `data-text` | Nothing to do, `TextsDialect` looks it up |
| With something filled in | `${@texts.of('Shared with %s.', name)}`, or `Texts.of(...)` in Java |
| One or several of something | `@texts.count(number, '%d wallet', '%d wallets')` |
| English words that mean two things | `person\|Pay %s`. What stands before the bar is not shown and tells the two apart |
| Written now, read later by somebody else | `Text.of(...)`, which is stored with its values and put together for whoever reads it |

Always write whole sentences. Other languages have their words in another order, so one that
is made of pieces cannot be translated. In a translation, `\u00ad` shows where a long word may
break on a phone.

A text without a translation fails `TranslationsUTest`, which says where it is. So does a
translation that is left over, or one that has lost a value. `MixedLanguagesTests` uses the
whole application in Bulgarian and then looks for English words on every page. A new page
fails it as well, until it is opened there.

For another language, add it to `Language`, with a file for its texts and a
`manifest-<code>.webmanifest`, and to `LANGUAGES` in `docs/app/js/texts.js`. The demo has
copies of the files, with a few texts of its own.

## Logging in

A password has 8 to 64 characters of any kind, spaces included. Nothing has to be mixed
into it. What is easy to guess is refused instead: keys that lie side by side, the same
few characters again and again, the most common words and the own username. So is
anything above 72 bytes, because BCrypt ignores the rest. Only long passwords in Cyrillic
or with emoji get there. `PasswordRules` has all of this in one place. Shorter passwords
from before keep working, like that of the demo account.

Everybody can add a second step to their login under Security. After the password it
asks for a code from an authenticator app (TOTP, RFC 6238), which gets its key from a
QR code. Each code works once. Eight recovery codes stand in for the app when the phone
is not there. They are shown once and stored as hashes. The key cannot be stored like
that, because codes are calculated from it: whoever can read the database can read it.

After five wrong passwords or codes in a row, an account has to wait for 15 minutes.
Nobody can guess their way in like that, but anybody who knows a username can cause the
pause. Sessions that are already open go on.

Security also lists the browsers in which somebody is logged in, since when and when each
was last used. Any of them can be logged out from there, or all but the one in use. The
page knows them by a random number: with the ID of a session, somebody could get into it.

A new password logs its owner out everywhere else. When an administrator changes the
status or the role of somebody, their sessions end as well. Sessions and wrong attempts
are kept in memory, so this works for one running instance.

Whoever logs in with a browser that they have not used before gets a notification, so a
stolen password does not stay unnoticed. For this each browser keeps a random number in a
cookie for a year, and the database has a hash of it for each account. The number does not
let anybody in. The first browser of an account is not mentioned.

A deactivated account keeps its money but gets no more: nobody can pay it, ask it for
money or split a bill with it. Administrators cannot deactivate or demote themselves, so
there is always one left.

A form that is older than the session is not sent. `OutdatedForms` leads back to its page
or to the login and says so, for every form in one place.

Whoever has neither the phone nor a recovery code needs help from somebody with access
to the database. This turns the second step off, and the password is enough again:

```sql
delete recovery_code from recovery_code
  join two_step on two_step.id = two_step_id join users on users.id = owner_id
  where username = 'Vik1234';
delete two_step from two_step join users on users.id = owner_id where username = 'Vik1234';
```

## Closing an account

Everybody can close their own account from their profile, with their password. The money
has to be out of it first, so that nothing gets lost: the page lists the wallets and
pockets that still have some. The only administrator has to make somebody else one before.

`AccountClosingService` does all of it in one transaction and locks things in the same
order as a payment does, cards first and wallets last. So money that is on its way either
arrives before, and the account stays open, or it is turned down.

The name, the e-mail address, the picture, the country and the password are deleted, and
so are cards, recurring payments, blocked shops, pockets, budgets, rate alerts, waiting
exchanges, chosen categories, scheduled transfers, notifications, the second step of the
login and the known browsers.
What does not have to be locked first is deleted by its own package when it hears of
`AccountClosed`. Open requests end, and so do transfers that others have scheduled to this
account. They are told about it.

Whoever saves in a pocket of somebody else leaves it. What is still theirs in it belongs to
the owner of the pocket from then on, and the page tells them beforehand how to get it back.

A wallet that they share stays with the other one, together with the money in it.

They leave their groups as well. What they owe there, or would get back, is written off. The
page says so beforehand, and the group says it afterwards.

Payments stay, because the other side needs them, too. The username stays with them, so
nobody else can register it and be taken for its owner.

## Currencies

The rates are the daily [reference rates of the European Central Bank](https://www.ecb.europa.eu/stats/policy_and_exchange_rates/euro_reference_exchange_rates/html/index.en.html).
The application loads them when it starts and every hour, without an account or a
key. Until that works, and whenever the bank cannot be reached, it uses the rates in
`application.properties` (`exchange.rates.USD=1.0695`) or the last ones it could load.
Every currency with a rate in that file can be chosen for a wallet. Set
`exchange.live=false` to stay with these rates and send no requests. The demo always
does: it has a copy of them in `docs/app/js/rates.js`, and a test compares the two.

The exchange page shows how a rate has moved in the last 30 or 90 days. That comes
from a second file of the bank, which is only loaded when there are new rates and is
kept in memory. Without it the page has no chart, and everything else works. People
can also ask to be told when a rate gets somewhere. `ExchangeRatesJob` looks for
those alerts after it has loaded the rates. Telling somebody and deleting their alert
is one transaction, so everybody is told once.

An exchange can wait for a better rate, too (`ExchangeOrder`). The same job makes it at the
first rate that is good enough, with the rate and the fee of that moment. The money is
not set aside: it stays in its wallet and can be spent until then. If there is too little
of it or a wallet is frozen, the activity shows the exchange as failed with the reason, and
it is not tried again. With `exchange.live=false` the page offers neither alerts nor
waiting, because the rates never change.

Every payment is stored with what it was worth in euros at that time, so budgets,
analytics and reports do not change with the rates. A price that the page has
converted is only charged if the rates are still the same.

Money that arrives in another currency is rounded down to whole cents and prices
are rounded up, so exchanging there and back never creates money. Totals are in
euros.

## Wallets for two

Two people can share a wallet (`SharedWalletService`). One of them opens it and invites the
other by their username, who has to accept. From then on both see what moves in it, and each
of them can use all of the money: add some, send it, pay with a card or pay for a plan.
Everybody is in one of them at most, and it does not count for the limit of a plan.

What moves in it is written down for each of the two, so it is in the activity, the budgets
and the statements of both. The entry of the one who did nothing says who it was
(`Transaction.copyFor`). If one of them adds money from a wallet of their own, or takes some
out, the other learns that it was them, and nothing about that wallet. What happened before
somebody has joined is not shown to them either.

What is meant for one person stays with them. Money that is sent to a username never arrives
in a shared wallet, a pocket cannot belong to one, and a card is only on the page of
whoever has created it.

Every payment locks the wallet and then checks once more who may use it. So the same money
is not spent twice, and somebody who has just left cannot pay from it any more.

Both can leave at any time. The money stays with the other one, who can invite somebody
else. Whoever leaves loses their cards, scheduled transfers and waiting exchanges with this
wallet, and their open requests for money into it end. The last one can close it when
it is empty.

## Cards

Cards are made up: no card network is connected, and only the last four digits of a
number exist. They can be tried out at the made-up shops in `app.card.model.Shop`.
Each shop has a category, which is where the spending categories in analytics come
from. A payment is declined if the card is frozen or used up, if its owner has blocked the
shop, if it would go over the card's monthly limit, or if its wallet cannot pay. Declined
payments stay in the activity with the reason.

A payment can repeat every week or every month, like a subscription (`RecurringPayment`).
No real shop is there to charge the card again, so `RecurringPaymentJob` does that in its
place, every hour and when the application starts. Every date counts once, also if the
application was down that day. A payment that is declined is not tried again before the
next date, and the owner gets a notification either way. The page with the cards lists
these shops with the date of their next payment.

A shop can be blocked there or on the page of one of its payments. After that, none of the
owner's cards pays there. That stops the payments but not the contract, and the page says
so: the shop stays on the list and is declined again on every date. A contract can be ended
here only because the shops are made up.

## Pockets

A pocket belongs to one wallet and has its currency. Its money is not part of the
wallet's balance, so it cannot be spent by accident, and it goes back when the
pocket is closed. Wallets and pockets together always hold the same amount before
and after such a move. In the activity it is a movement of its own, and analytics
leave it out because nothing was spent.

An amount can also go into a pocket by itself, every week or every month. A job does that
soon after midnight, after the scheduled transfers, the plans and the recurring card
payments, because what has to be paid comes first. Like a scheduled transfer, every date counts once, also if the
application was down that day, and one that fails is in the activity with the reason and
is not tried again. The page says when the target is reached at that pace. Once it is, by
whatever way, nothing more goes in by itself, and its owner gets a notification. The last
amount is only what is missing. Dates that come during a pause are skipped.

One pocket of each wallet can collect the change of card payments. A payment of €4.30
then takes another €0.70 out of the wallet and puts it into the pocket, as a movement
of its own that is linked to the payment. A whole amount has no change. The change can
also go in 2, 3, 5 or 10 times, which every pocket remembers for itself. If too little
is left in the wallet for it, the payment goes through and nothing is moved, also not
the change once.

Others can save in a pocket, too, if its owner invites them and they accept, ten people at
most. All of its money counts as the owner's, and only the owner can take it out and close
it. The page says so before anybody joins. The pocket remembers who has added how much, so
nobody loses anything without seeing it:

- What the owner has put in is used first. If that is not enough, the others share the rest
  by how much they still have in it, exactly to the cent, and they are told about it.
- When the pocket is closed, or somebody is removed, everybody gets back what is left of
  theirs. If one of them cannot receive money at that moment, nothing changes at all.
- Whoever leaves gets their money back at the end, or when the owner gives it back before.

Money that somebody adds is an ordinary transfer to the owner, who puts it into the pocket
at once, and it comes back the same way. So the statements of both explain every cent. The
pocket is always locked first, so nobody can add anything to one that is being closed.

## Requests

A request asks one other user for an amount and says which wallet it is for. Only
the person asked can pay or decline it, only the one who asked can cancel it, and
only as long as it is open. Paying makes an ordinary transfer. From a wallet in
another currency the price is rounded up, so the amount arrives in full. A payment
that is not possible leaves the request open.

A bill that is split becomes one request for each person. The shares are whole cents
and add up to the total. Cents that are left over go to the first ones, beginning
with the person who splits the bill.

Everybody also has a link, and a QR code of it, for people whose username they do not
know: `/pay?to=anna2026&asked=12.50&currency=EUR&note=Pizza`. Opening it fills in a
transfer and sends nothing. Whoever has to log in or register first gets back to the link
afterwards. The login only does that for these links, so no address can make it lead to
another page. Anybody can write such a link, and whoever opens it cannot correct it, so
`PaymentLinks` leaves out what makes no sense in it.

The link begins with the address that the page was opened with. Behind a proxy that
handles HTTPS, set `server.forward-headers-strategy=framework`, or it begins with `http`.

## Groups

A group collects the bills of a flat, a journey or a dinner. Everybody in it adds what they
have paid, and the page says who still has to pay whom. All of its bills are in one
currency, which is chosen at the beginning. People are invited and have to accept: before
that they see nothing of the group and cannot owe anything. Fifteen people fit into one.
Nobody is in charge of it, so everybody can add bills, invite others and rename it.

A bill is shared equally between those who take part in it. The shares are whole cents and
add up to the amount. Cents that are left over stay with whoever has paid. A card payment
can be added from the activity of the one who has paid, without typing it again.

`Debts` only looks at what everybody gets back or owes in total, and finds the fewest
payments that make everybody even. Four people need three at most, however many bills there
were, and fewer if some of them are even among themselves. A debt can be settled in three ways:

- Whoever owes it pays at once, from a wallet in any currency. That is an ordinary transfer.
- Whoever gets it requests it like any other amount. The group knows when that is paid.
- Whoever has got it already, for example in cash, marks it as paid. No money moves then.

Whatever changes a group locks it first, then a request and then the wallets. An amount that
is no longer the one on the page is turned down, so nobody pays the same debt twice. A bill
can be removed by whoever has added or paid it, as long as everybody who shares it is still
there. What was paid through the application stays, because the money has moved.

Only those who are even can leave a group, and the last one takes it with them.

## Scheduled transfers

A transfer can be made later: once, every week or every month. `ScheduledTransferJob`
looks for those that are due every hour and when the application starts. A transfer
moves on to its next date in the same database transaction as the money, so each date
is paid once, however often the job runs, and dates that passed while the application
was down are made up for. Months are counted from the first date: the 31st becomes the
last day of a shorter month and the 31st again after it.

A payment that is not possible stays in the activity with the reason. It is not tried
again, and the next date follows as planned. Dates that come during a pause are skipped.

## Plans

A plan is paid for a month or a year. When that time is over it renews, and the price
is taken from the main wallet. Three days before, its owner gets a notification with the
day and the price, and the plans page warns if that wallet is frozen or has too little in
it. If the payment fails, the plan ends and the free one begins: there is no debt and no
second try. The renewal can be turned off at any time, and the plan then stays until its
last day. Yearly plans only renew if their owner turns that on.

`PlanRenewalJob` looks every hour and when the application starts. Nobody is charged
without the notification. Where a plan was already over, because the application was down
or because older versions never renewed anything, the owner is told first and has the
three days as well. The time in between is not charged.

## Budgets

A budget is the most somebody wants to spend in a calendar month, on everything or
on one category. It uses the same totals as analytics: only payments that went
through, converted to euros, and nothing that stays with the same person. It warns
from 80% on and says how much is left for each day. It is there to look at and never
stops a payment.

## Categories

What was bought with a card has the category of the shop, and everything else says what kind
of payment it is, like a transfer or a plan. On the page of a payment its owner can put it into
another category, alone or together with all others at the same shop or to the same person. New
ones follow then, until something else is chosen. What was not spent has no category to choose:
income, and money that moves between a person's own wallets and pockets.

Analytics, budgets, the search and the CSV file use the category that was chosen. The reports for
administrators do not: they are about kinds of payments on the whole platform.

## Statements

Every wallet has a statement for each month since it was opened: what was in it at the beginning
and at the end, what came in and went out, and every movement with the balance after it. It is in
the menu of the wallet and is made for paper. The browser can print it or save it as a PDF, without
the navigation and in light colours also if the page is dark.

Only the balance of today is stored. The one at the end of an earlier month is that balance
without everything that moved later, so the figures always add up. Declined payments are not on
it, because they moved nothing. The categories are not either: how somebody sorts their spending is
nobody else's business. In a wallet for two, a statement begins on the day somebody has joined it.

## Notifications

Services publish an event when money was moved or a request was sent or answered.
`Notifier` turns those into notifications once the change is committed, in threads of
its own. If that fails or takes long, the payment does not notice, and a payment that
is rolled back tells nobody. A budget tells its owner once when it gets close to its
limit, and once when it is used up.

E-mails are separate from that. They follow the address in the profile.

## Reports

Administrators see what happens on the whole platform: the money in all wallets and
pockets, by currency and in euros, what came in from outside and went out again, the
payments of the last 30 days and why some of them failed, and how many people are on
each plan. The database adds everything up, so the page does not have to load every
transaction. What people send each other is counted once and does not leave the platform.
What moves in a wallet for two is counted once, too.

## Layout

Packages are organised by feature rather than by layer.

| Package | Holds |
| --- | --- |
| `app.user`, `app.wallet`, `app.transaction`, `app.subscription` | Model, repository and service per feature |
| `app.card` | Virtual cards that pay from a wallet, shops that charge them regularly, and shops that are blocked |
| `app.pocket` | Money put aside from a wallet, by hand or regularly, alone or together with others |
| `app.request` | Asking other users for money, alone or as shares of a bill |
| `app.group` | Bills that several people share, and who still has to pay whom |
| `app.schedule` | Transfers that are made later, once or again and again |
| `app.exchange` | Exchange rates, how they have moved, alerts, and moving money between a user's own wallets, at once or at a better rate |
| `app.analytics` | Reads transactions back as a spending summary or a monthly statement |
| `app.budget` | The most to spend in a month, compared with that summary |
| `app.report` | Totals over everybody, for administrators |
| `app.language` | What the application says in each language, and how amounts are written there |
| `app.web` | Controllers, DTOs and mappers |
| `app.security` | Logging in: the password, the code after it, the limit of attempts and open sessions |
| `app.twostep` | The second step of a login: its key, the codes and the recovery codes |
| `app.device` | The browsers in which somebody has logged in before |
| `app.notification` | What people are told in the application, and the client for the e-mail service |
| `app.init` | A sample call to another service when the application starts |
| `app.event`, `app.email`, `app.gift` | Application events and their listeners |
| `app.job` | What runs by the clock |

## License

[MIT](LICENSE). The fonts and icons keep their own licenses, see [Design](#design).
