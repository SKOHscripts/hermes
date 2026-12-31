package com.skohscripts.hermes.conformance

/**
 * What the work items of City Library say (demo R2), each written by hand: `theme | title | description`, one by line, in
 * the order in which they ended, under `# release | its goal`. A theme ends with `!` for a bug and with `~` for a chore.
 * `@name` before the theme names a work item for [CityLibrary] and for the other texts, where `{name}` is its number, or
 * its address in another tracker.
 */
internal object CityLibraryTexts {
    /** The releases that the website delivered, the oldest first. */
    const val WEBSITE_DELIVERED = """
# 1.0 | Find a book from home, and see whether it is on the shelf.
search~ | Import the catalogue of the twelve branches
search | Find a book by its title
search | Find the books of an author
search | Say on which shelf a book stands
search | Show whether a copy is free right now
search~ | Refresh the catalogue every night
accounts | Open a page for each branch, with its address
search! | Ignore the accents typed in a search
notices | Write to the library from the website
search | Show the cover beside the title
loans | Say how long each kind of book is lent
accessibility | Reach every link of the first pages with the keyboard
# 1.1 | Sign in with a library card, and follow one's loans.
accounts | Sign in with the number of the card
accounts | Choose a password on the first visit
accounts | Receive a new password by e-mail
loans | List what one has at home
loans | Colour the loans that are late
accounts! | Accept a card number typed with spaces
loans | Tell how many more books one may take
accounts | Change one's postal address
accounts~ | Lock a password after five wrong ones
loans! | Hide a book that was returned the same day
search | Mark in the catalogue the books one has at home
accessibility | Give each field of the sign-in page a name that is read aloud
notices | Thank a reader who has just signed up
# 1.2 | Renew and reserve without going to the desk.
loans | Renew a loan in one press
loans | Refuse a renewal when somebody waits for the book
loans | Say until when a renewed book may stay
reservations | Reserve a book that is out
reservations | Choose the branch where the book will wait
reservations | Cancel a reservation
reservations! | Keep the rank of a reader who changes branch
notices | Send an e-mail when a reserved book is ready
reservations | Show the rank in the queue
loans! | Count the renewals over all the branches
accounts | See one's reservations and loans side by side
reservations~ | Free a book that nobody collected after a week
payments | Show the total of the late fees
accessibility | Announce the result of a renewal to a screen reader
# 1.3 | Open the app: the catalogue and the loans, in the pocket.
search~ | Give the app its own way into the catalogue
loans~ | Give the app the loans of the reader who signed in
accounts | Invite the readers to install the app
search | Sort the results by year
search | Keep the filters from one search to the next
loans! | Show the right branch for a book returned elsewhere
search | List the new books of the month
accounts~ | Sign a reader out after half an hour
notices | Add a link to the app in each e-mail
search! | Find the books whose title is a number
reservations | Reserve from the list of the results
accessibility | Raise the contrast of the grey texts
loans | Print the list of one's loans
# 1.4 | Follow a reservation from the queue to the shelf.
reservations | Tell when a reserved book should arrive
reservations | Show on which shelf the reservation waits
reservations | Pause the reservations during the holidays
reservations! | Stop counting a cancelled reservation in the queue
reservations | Put two branches in one reservation
notices | Remind a reader of a book that waits for them
search | Say how many readers wait for a book
reservations~ | Print the slips of the reserved books in the branch
loans | Lend at once a reserved book that comes back
accounts! | Keep the chosen branch after signing out
reservations | Limit the reservations to ten by reader
accessibility | Read the rank in the queue as a sentence
# 1.5 | Notices that say one thing, and arrive in time.
notices | Write the notices in plain words
notices | Choose between e-mail and text message
notices | Stop a notice with one link
notices! | Send no notice for a book returned the day before
notices~ | Send the notices from the address of the library
notices | Put the title of the book in the subject of the e-mail
notices | Tell the readers of a branch that it closes for a day
loans | Offer to renew from the notice itself
notices! | Send one notice when three books are late
accounts | Confirm a phone number with a code
notices~ | Keep a copy of the notices for a year
payments | Announce a late fee before it starts
search | Follow an author and be told of a new book
accessibility | Give the e-mails a version without pictures
# 1.6 | A catalogue that everyone can read.
accessibility | Enlarge every page without losing a word
accessibility | Follow the pages in the order one reads them
accessibility | Show where the keyboard is on the page
accessibility | Write what a picture shows
accessibility | Offer a dark theme
search | List the audio books apart
search | Find the books printed in large letters
search | Say the reading level of a book for children
loans | Lend the audio books as files
accessibility! | Keep the menu open under the keyboard
search! | Read the dates of the magazines in the right order
accounts | Choose bigger letters once for all visits
notices | Read the notices on a telephone line
# 1.7 | The right book, in the right branch.
search | Show the nearest branch that has the book
search | Filter the results by branch
reservations | Move a book from one branch to another on request
reservations~ | Plan the van that goes round the branches
loans | Return a book in any branch
loans! | Count the days in the van out of the loan
search | Show a map of the branches
accounts | Follow two favourite branches
reservations | Say in which van a reservation travels
search~ | Count the copies of each branch every hour
notices | Tell that a book has changed branch
payments | Forgive the fee of a book lost in the van
accessibility | Describe the way to each branch in words
# 1.8 | Children, parents and schools.
search | Open a catalogue for children, with pictures
search | Choose books by age
accounts | Give a card to a school class
loans | Lend thirty books to a class for a term
reservations | Reserve one title in twenty copies
search | List the books of the school programme
accounts | Ask a parent before a child signs up
notices | Write to the teacher, not to the pupils
loans! | Keep the games out of the count of the books
search | Show the series in their order
payments | Charge no late fee to a child
accessibility | Offer a letter that readers with dyslexia prefer
# 1.9 | Fast on the busiest day of the year.
search~ | Answer a search in less than a second
search~ | Keep the most asked pages ready
loans~ | Load the list of loans in one go
search! | Give the same results on the second page
reservations~ | Hold a thousand reservations a minute
search | Suggest the title while one types
accounts | Stay signed in on one's own computer
loans! | Refuse a double press on "Renew"
search | Show the books most borrowed this week
notices~ | Send ten thousand notices before eight o'clock
reservations | Join the queue of every edition at once
accounts~ | Move the accounts to the new server
search | Correct a title typed with a mistake
accessibility | Keep the pages usable on an old computer
# 1.10 | The opening hours and the events of every branch, up to date.
@hours notices | Show the opening hours of every branch | The hours were on twelve posters. They are now on the page of each branch, on the results of a search and in the notices.
search | Say whether the branch is open right now | Part of {hours}. A green or a grey sign beside the name of the branch, with the hour at which it opens next.
@holidays notices! | Follow the public holidays in the opening hours | Part of {hours}. A branch showed "open" on the first of May. The days off now come from one list for the twelve branches.
notices | Let each branch change its own hours | Part of {hours}. The person at the desk changes the hours of the week without asking the team, and the page follows within a minute.
reservations | Give a pickup day when the branch is open | Part of {hours}. A reservation no longer says "from Monday" for a branch that is closed on Mondays.
@events notices | List the events of each branch | Readings, workshops and film evenings, by branch and by week, with the number of seats left.
reservations | Book a seat for an event | A reader books up to four seats with their card, and frees them with one press.
search | Show the books that go with an event | The page of a reading shows the books of its author, and says which branch has them.
notices | Remind a reader of an event the day before | The reminder says where, when, and how to free the seat for somebody else.
loans | Allow a renewal at the desk during an event | The desk stays open for returns and renewals when the rest of the branch hosts an evening.
notices~ | Import the events of the last two years | The branches kept them in twelve files. They are now in one list, which the reports read.
accounts | Follow the events of a favourite branch | A box on the page of the branch. The events of the week arrive on Monday morning.
accessibility | Say which events have an interpreter | A sign on the event, and a filter that shows those only.
"""

    /** The release that the website prepares: what is done, then what is not. */
    const val WEBSITE_NEXT = """
# 2.0 | One account for the whole family, and fees paid online. Promised to the libraries for this day.
accounts | Let a parent add a child to their account | A parent types the number of the child's card and its code. Both cards then show under one name.
accounts | Show every card of the family on one page | Name, branch and number of loans of each card, and the day it expires.
loans | Renew the loans of the whole family at once | One press renews what can be. The page then lists what could not, and why: somebody waits, or the limit is reached.
payments | Show what each fee is for, line by line | The title, the day the book was due, the day it came back and the price by day.
notices | Let a parent receive the notices of their children | A child under 12 has no e-mail address: the notices went nowhere. The parent now gets them, with the name of the child first.
@reminder notices | Send a reminder two days before a loan is due | Readers miss the day a loan is due. Send a reminder two days before, with a button that renews the loan.
reservations | Collect the reservations of the family with one card | Any adult of the family may take the books that wait for the others.
loans! | Count the loans of a child in the limit of the child only | A parent with three children reached the limit with books that were not theirs.
search | Remember the branch of the family in the catalogue | The results start with the branch where the family goes, on every device where one is signed in.
accounts~ | Keep the history of the loans when two accounts are joined | A reader who had two cards loses nothing: the two histories become one, in the order of the days.
payments | Explain how a fee is given back when a lost book is found | The page says how long it takes, and what proof the library asks for.
"""
    const val WEBSITE_NEXT_OPEN = """
# 2.0
@account accounts | Give each reader one account for the website and the app | The website and the app each keep their own list of readers. Merge them, so that a reader signs in once and finds the same family on both. The rest of the family account waits for this.
@signin accounts | Sign in once for the website and the app | Whoever is signed in on the website is signed in on the app of the same phone, and the other way round.
@childfees payments | Pay the fees of a child from the account of the parent | The parent sees the fees of the whole family in one amount, and pays them in one go.
@choices notices | Choose once how each notice arrives | E-mail, text message or the app: one choice for the family, instead of one by card and by device.
@erase accounts | Close an account and erase what it holds | A reader who leaves asks for it on the page. What the law asks the library to keep is listed first.
@waive payments | Let a library waive a fee | The desk removes a fee and says why. The libraries do not agree on who may do it: request 4025 has to be decided first.
@limit loans | Lend to a family within the limit of all its cards | Four cards of ten books make forty, wherever they are borrowed. It needs the limit that each branch will set, {limits}.
@pay payments | Pay a late fee by card on the website | The page of the bank opens, the fee is gone when it closes. Nothing of the bank card is kept by the library.
@cancel reservations | Let a parent cancel the reservation of a child | From the page of the family, with a word to the child if they have an address.
@adults search | Hide the books for adults from the account of a child | The catalogue follows the age written on the card. A parent may open it, card by card.
@move accounts~ | Move the old accounts to the new list of readers | 41,000 accounts, by groups of a thousand, at night. A reader who signs in meanwhile is moved first.
@byday loans | Show the loans of the family by due day | One list for the whole family, the most urgent first, with the name of the child beside the book.
@receipt payments | Send a receipt for each fee paid | By e-mail, with the number that the accountant of the library asks for.
@group payments | Group small fees into one payment | The bank takes the same price for 20 cents as for 20 euros. Wait until the fees reach 2 euros, or the end of the year.
@family accounts | Family accounts | All that a family does with one sign-in: the cards, the loans, the fees and the notices. Its work items are in the website and in the app.
"""

    /** The release after it. */
    const val WEBSITE_LATER = """
# 2.1 | Reading lists, and a word on what to read next.
@limits loans | Let each branch set its own limit of loans | Small branches lend five books, the biggest one twenty. The number is written on the page of the branch.
search | Save a search and be told of new books | A reader saves "crime novels in large letters" and gets a line when a new one arrives.
search | Suggest a book from the last ones borrowed | Three titles under the list of loans, never one that the reader had already.
search | Keep a list of the books to read | One press on the page of a book. The list says which ones are free in the favourite branch.
search | Share a reading list with a friend | By a link that anyone may open, and that the reader may close.
loans | Say how long a book usually stays out | "Usually back in 9 days", from the loans of the last year.
reservations | Reserve the next book of a series | When a reader borrows the first one, the page offers the second, already reserved for the right week.
reservations | Show the quietest hours for a pickup | A small chart on the page of the branch, from the loans of the last month.
notices | Send one summary of the week instead of five notices | For the families who read a lot. What is urgent still arrives at once.
accounts | Choose the language of the account | English and four others at first, for the pages and for the notices.
accessibility | Offer every cover with a text that describes it | 60,000 covers. Start with the books for children, where the picture matters most.
search~ | Replace the engine of the catalogue | The one of today is no longer maintained after next year.
"""

    /** What came in the last four weeks: the notices of late fees confuse the readers. */
    const val WEBSITE_RISING = """
payments! | The notice of a late fee does not say which book it is for | A reader with nine loans had to call the library. Two branches report the same.
payments! | The amount of the notice is not the one of the account | The notice is written at night, the fee grows at noon: the two never agree.
payments! | A fee shows twice after a renewal | Seen with a book renewed on the day it was due. The second line goes away the next morning.
payments! | Readers pay a fee that the library had cancelled | The notice left before the desk removed the fee. The library then has to give the money back.
payments! | The link of the notice opens the home page, not the fee | Readers who come from the notice do not find where to pay, and write to the desk.
"""

    /** Old ideas that nobody planned. */
    const val WEBSITE_IDEAS = """
accessibility | Read the catalogue aloud | Asked by the home service. No voice was found that says the names of the authors well.
accessibility | Explain the website in sign language | Six short films, one by page. Nobody knows who would keep them up to date.
accessibility | Print the catalogue in large letters for the home service | 400 pages, twice a year. The price was never asked.
accessibility | Let a reader choose the space between the lines | Asked once, by a teacher.
accessibility | Describe the rooms for readers in a wheelchair | Doors, lifts and tables of the twelve branches: somebody has to go and measure.
search | Search with the photo of a cover | Seen in a shop. It needs a picture of every book.
search | Show the shelves of a branch on a plan | The shelves move twice a year.
search | Find a book from one sentence of it | "It starts with a letter found in a coat." The desk does it better.
loans | Lend tools and garden seeds | A drill has no author. The catalogue knows only what is read, listened to or played.
loans | Pass a book from one reader to the next | Without coming back to the branch. Who is responsible for it on the way?
loans | Show how much a reader saved by borrowing | The price of the books is not in the catalogue.
reservations | Reserve a seat in the reading room | Only two branches are ever full.
reservations | Reserve a room for a club | The branches do it on paper, and like it.
reservations | Bring a reservation home by bicycle | A volunteer offered to try one winter.
accounts | Give points to the readers who return early | The libraries feared that children would stop borrowing long books.
accounts | Show a summary of the year | "You read 31 books." Some readers do not want us to count.
accounts | Sign in with the account of the city | The city has changed its own twice since.
notices | Print the notices on paper for those who ask | Request 4026. The libraries do not agree on who pays for the stamps.
notices | Write the notices in twelve languages | Nobody could check the translations.
notices | Announce the meetings of the book clubs | The clubs have their own list.
"""

    /** What the website closed outside a release, the last first. */
    const val WEBSITE_REPAIRS = """
search! | Show the results again after pressing "Back" | The browser asked for the page twice, and the second one was empty.
accounts! | Accept the new cards, which have one digit more | The city prints them since last month. The check of the number was too strict.
loans! | Sort the loans by day, not by the name of the day | "Friday" came before "Monday".
payments~ | Compare the fees with the books of the accountant | 12 lines of 9,000 differed, all from the week when the clocks changed.
search~ | Renew the certificate of the website
notices! | Stop the e-mails that arrive empty in one mailbox
reservations! | Free the reservations of a reader who moved away
accounts! | Allow an apostrophe in a name
search! | Repair the link to the books of the partner towns
payments! | Round the fees to the cent
loans! | Return a book scanned twice only once
search~ | Clean the authors written in two ways
notices! | Write the hour of the branch, not that of the server
accounts~ | Remove the test readers
reservations! | Let the last copy be reserved
search! | Show the magazines without a number
loans~ | Archive the loans of five years ago
accounts! | Keep the capital letters of a password
notices~ | Move the e-mails to another provider
search! | Load the covers when the connection is slow
loans! | Show the loans made while the network was down
reservations~ | Write down why a reservation was cancelled
payments~ | Count the fees by branch for the yearly report
accounts! | Send the welcome e-mail once
search~ | Measure how long a search takes
notices! | Remove the line break in the subject
loans! | Keep the due day on a leap year
reservations! | Refuse a reservation for a closed branch
accounts~ | Ask the readers to check their address
search! | Search again when the first try fails
loans~ | Merge the two lists of the kinds of loans
notices! | Reply to the reader, not to the robot
accounts! | Explain why a card has expired
search! | Hide the books that were withdrawn
payments! | Say who to call about a wrong fee
reservations! | Show the reservations of the last branch added
search~ | Save the catalogue every night
loans! | Allow a return on a day off
accounts~ | Count the readers of each branch
notices~ | Test the text messages with two operators
search! | Show the books without an author
accounts! | Open the page of the account on a tablet
loans~ | Describe how to repair a loan by hand
search~ | Choose the first server
"""

    /** The releases that the app delivered, on the days of the website from 1.3 on. */
    const val MOBILE_DELIVERED = """
# 1.3 | The first app: search and see what one has at home.
search | Look up a title from the phone
search | Scan the barcode of a book
loans | See at a glance what is due this week
accounts | Sign in by scanning the card
search | Open a book of the results with one thumb
accounts | Stay signed in between two uses
loans~ | Keep the list of loans when there is no network
accessibility | Speak each button for those who do not see it
search~ | Publish the app in the two stores
# 1.4 | Reserve on the move.
reservations | Reserve while standing in front of an empty shelf
reservations | Turn the phone into a slip at the desk
reservations | Swipe a reservation away
loans | Extend a loan with a swipe
reservations! | Show the pickup branch and not the home one
search | Look for a book by voice
reservations | See the reservations on the first screen
accounts | Change the pickup branch in the app
search! | Close the keyboard after a search
accessibility | Double the size of the buttons of the desk screen
# 1.5 | Notices on the phone.
notices | Receive a notice on the phone when a book is ready
notices | Choose the hour of the notices
notices | Silence the phone at night
notices! | Open the right book from a notice
loans | Count the days left on the icon
notices~ | Ask for the permission at the right moment
notices | Group three notices into one
accounts | Say on which phone one is signed in
notices! | Send nothing after signing out
search | See the last searches
accessibility | Make a notice vibrate as well as ring
# 1.6 | An app for every eye and every hand.
accessibility | Give the app a dark theme
accessibility | Name the pictures for the voice of the phone
accessibility | Walk through the app with a switch
accessibility | Slow down what moves on the screen
search | Listen to the first minutes of an audio book
loans | Play an audio book in the app
loans! | Keep the place in an audio book
search | Find an audio book by its reader
accounts | Lock the app with a code
notices! | Show the whole text of a long notice
# 1.7 | Which branch is near me?
search | Show the branches around the phone
search | Say how long the walk to a branch is
reservations | Pick up in the branch one passes by
search! | Work when the phone hides its position
loans | Find where to return a book tonight
notices | Tell that one stands near a book that waits
search~ | Draw the map without a third party
reservations | See the van on the way
accessibility | Give the way in words, without the map
# 1.8 | An app that children like.
search | Browse the books for children by picture
accounts | Hand the phone to a child without fear
loans | Collect a stamp for each book returned
search | Tap a hero to see all the adventures
loans | Read a picture book on the screen
notices | Address a child by their first name
search! | Pause the sound of a story when the phone rings
accounts~ | Collect nothing about the children
reservations | Let a class choose its next book by a vote
search | Read a rhyme of the day
accessibility | Write the stories in short lines
# 1.9 | Quick, even on an old phone.
search~ | Open the app in two seconds
search~ | Halve the size of the app
loans~ | Load the covers only once
search! | Survive a tunnel in the middle of a search
notices~ | Spare the battery
reservations! | Send a reservation once the network is back
search | Remember the page one was reading
accounts! | Update the app without signing out
loans~ | Support the phones of six years ago
accessibility | Leave more time to press twice
# 1.10 | The branch in the pocket: hours and events.
search | Put the hours of the nearest branch on the first screen | One line: "Open until 18:00", or the hour at which it opens tomorrow.
notices | Warn before leaving home when the branch is closed | A notice in the morning, for the readers who have a book to collect that day.
reservations | Keep the ticket of an event on the phone | The ticket opens without a network, with a code that the desk scans.
notices | Add an event to the calendar of the phone | The place and the hour follow when the branch changes them.
search | Swipe through the events of the week | One card by event, with its picture and the seats left.
loans! | Show the returns made during an event | They came the next day, and readers believed that they had lost a book.
accounts | Choose which branches to follow | Up to three, on the first screen.
accessibility | Announce the hours in the order of the week | The voice of the phone read the closed days first.
search! | Show the events of a branch that has only one | The list stayed empty below two.
notices! | Cancel the reminder of a cancelled event | 14 readers came for nothing.
"""
    const val MOBILE_NEXT = """
# 2.0 | One account for the whole family, and fees paid from the phone.
accounts | Switch between the cards of a family in the app | A touch on the name at the top opens the other cards.
accounts | Scan the card of a child to add it | The camera reads the card, the parent types its code.
loans | Show whose loan each book is | A colour and an initial by member of the family.
notices | Gather the notices of the family on one screen | The unread ones first, whoever they are for.
reservations | See which branch keeps each reservation of the family | With the last day to collect it.
loans | Extend a loan for a child from the phone of a parent | The same rules as at the desk, and the same words when it is refused.
search | Filter the books by the age of a child | The age comes from the card, and the parent may change the filter.
"""
    const val MOBILE_NEXT_OPEN = """
# 2.0
@card accounts | Show the library card in the app | The desk scans the phone instead of the card. The app must know that the card is still valid, which the card service of the city does not say yet: {valid}.
@remindapp notices | Send a reminder two days before a loan is due | Readers miss the day a loan is due. Send a reminder two days before, with a button that renews the loan.
@payapp payments | Settle a late fee from the app | With the page of the bank that the phone knows, and the finger instead of the code.
@shelf loans | Borrow at the shelf with the camera | The reader scans the book and leaves. The gate of the branch is told that the book is lent.
@upgrade accounts | Move from the old app without signing in again | The new app finds the reader of the old one on the same phone.
payments | Keep the receipts of the fees on the phone | The last twelve months, to show at the desk or to the insurance.
@finger accounts | Open the app with a fingerprint | For the parents whose children play with the phone.
reservations | Tell the branch that one is on the way | The desk prepares the books. Useful for the readers who park in front of the door.
notices | Stop the notices of a card that left the family | A young reader who turns 18 takes their card back, and their notices with it.
"""
    const val MOBILE_LATER = """
# 2.1 | Reading lists that travel.
search | Carry the reading list without a network | It is read in the train, and brought up to date when the phone is back online.
search | Scan a book in a shop to see which branch has it | The barcode is the same. Say it with the hours of the branch.
notices | Say that a book of the list has come back | At most one a day, in the branches that the reader follows.
loans | Add the due days to the calendar of the phone | One entry by day and not by book.
reservations | Order the reservations by the nearest branch | For those who have several to collect on the way home.
accessibility | Follow the size of the letters of the phone | The app keeps its own size today, whatever the phone asks.
"""
    const val MOBILE_RISING = """
payments! | The notice of a fee opens nothing in the app | The reader touches it, the app opens on the first screen, and the fee is nowhere.
payments! | The app still shows a fee paid at the desk | Until the next morning. Three readers came back with their receipt.
payments! | Readers ask what the fee of a lost card is | The line only says "other". 11 messages in two weeks.
"""
    const val MOBILE_IDEAS = """
accessibility | Guide a blind reader to the shelf by sound | It needs a beacon on each shelf. A school offered to try.
accessibility | Hold the phone and the books with one hand | Everything would have to go down to the bottom of the screen.
accessibility | Vibrate when a book is scanned | Some phones do not vibrate at all.
search | Recognise a book by its spine | The titles are too small on half of them.
search | Put the new books on the locked screen | Nobody could say which ones.
loans | Play a game with the books one has read | An idea of the holidays.
loans | Lend to a friend by touching the two phones | The library would not know who has the book.
reservations | Draw the way to the shelf inside the branch | The phone does not know where it is once inside.
reservations | Show the rank in the queue on a watch | Two readers asked for it.
accounts | Keep the card in the wallet of the phone | The two stores ask for a yearly fee.
notices | Hear the notices in the car | It was never tried.
notices | Send the notices to the tablets of the schools | The schools change their tablets every year.
"""
    const val MOBILE_REPAIRS = """
loans! | Refresh the loans when the app wakes up | A book returned at noon was still there at night, and readers wrote to the desk.
search! | Rotate the screen without losing the results | Seen on tablets only. The search started again from nothing.
notices! | Show an emoji of a notice as a picture | One phone replaced it with a square.
search~ | Raise the version of the tools that build the app | The store refuses the old one from the next month on.
accounts! | Forgive a space at the end of a name
reservations! | Refresh the queue by pulling it down
loans~ | Report the crashes without the name of the reader
search! | Read a barcode in poor light
payments! | Align the amounts on small phones
notices~ | Follow the new rules of the store on notices
accounts! | Show the password while typing it
search~ | Write the texts of the store again
loans! | Play an audio book with the screen off
reservations~ | Try the app with ten readers in a branch
search! | Leave the camera when it is refused
notices! | Count the unread notices once
accounts~ | Answer the comments of the store
loans! | Stop an audio book at the end of the chapter
search~ | Test the app on twelve phones
payments~ | Hide the fees of a closed account
search! | Show the results in the order of the website
accounts! | Repair the scan of the oldest cards
reservations! | Say that a branch is closed for works
loans! | Show a long title on two lines
search~ | Translate the buttons that were left in English
notices! | Send the notice of the day before midnight
accounts! | Leave the help page with the back button
search! | Zoom on a cover
loans~ | Reduce what is asked from the server
reservations! | Accept a press at the edge of the screen
search! | Repair the first screen of the smallest phones
accounts~ | Sign the app with the new key
search~ | Draw the icon of the app
"""

    /** What the card service of the city closed, the last first. */
    const val CARDS_CLOSED = """
accounts | Send the new card numbers to the libraries every hour | They came once a day: a card made in the morning was refused until the next one.
accounts! | Refuse a card that was reported lost | The report stayed in the mailbox of the city. It now blocks the card at once.
accounts~ | Move the list of the cards to the new server of the city | Done on a Sunday, with one hour without an answer.
accounts | Print the name of the branch on the card
accounts! | Tell a wrong number from an unknown card
accounts~ | Delete the copies of the list on two old computers
accounts | Give a card in the week when one moves in
accounts! | Accept the names that hold a hyphen
accounts | Lend a card to a visitor for a month
accounts~ | Agree with the libraries on the words of the card
accounts | Change the photo of a card
accounts! | Stop printing two cards for one reader
accounts~ | Count the cards of each district
accounts | Replace a broken card at the town hall
accounts! | Print the accents of a name
accounts~ | Write how the service is stopped and started
accounts | Give a free card under eighteen
accounts! | Close the card of a reader who left the city
accounts~ | Choose the paper of the new card
accounts | Tell a reader that their card expires
accounts! | Read the number of the card backwards no more
accounts~ | Check the list of the cards once a year
accounts | Ask for a card with a form
accounts! | Keep the leading zeros of a number
accounts~ | Train the desk of the town hall
accounts | Accept a proof of address on the phone
accounts~ | Move the forms out of the paper files
accounts! | Repair the printer of the cards
accounts | Give the libraries a way to ask about a card
accounts~ | Describe the answer of the service
accounts | Write the first list of the cards
accounts~ | Name the person in charge of the cards
"""
    const val CARDS_OPEN = """
# 3.0 | A card service that answers at once.
@valid accounts | Say at once whether a card is still valid | The website and the app ask, the service answers in under a second: valid, expired, lost or unknown.
accounts | Say how many loans a card still allows | From the number that each library sends every hour.
accounts | Warn the libraries when a card is blocked | Within a minute, instead of the list of the evening.
accounts | Accept the cards of the neighbouring towns | Three towns signed. Their numbers have another length.
accounts | Renew a card without coming to the town hall | The reader confirms the address, the service keeps the photo.
accounts~ | Erase the cards unused for ten years | About 6,000, after a letter that gives two months to answer.
accounts! | Keep answering when the network of the city is down | From the copy of the night, with a word that says so.
accounts~ | Write down who read the data of a card | The city asks for it before the end of the year.
"""
}
