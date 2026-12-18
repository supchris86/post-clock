# Post Clock privacy policy

Post Clock is a clock app that syncs with your own Mailflare server. It sends nothing anywhere else.

- **Mailflare.** When you sign in, Post Clock sends the email and password you type to your Mailflare server over
  HTTPS, and keeps only the sign-in session Mailflare gives back (Mailflare ends it after 30 days). It reads and saves
  your clock — alarms, Bedtime and its sleep history, world clocks, the stopwatch and the timer — on that server.
- **Wake-ups.** So that a change or a Stop on another device reaches the phone at once, Post Clock registers a
  Firebase Cloud Messaging token with your Mailflare server. The messages are encrypted for the phone; Google carries
  nothing readable.
- **On the phone.** Alarms, the timer and a copy of your clock are kept in the app's own storage so they ring
  offline. Signing out removes them from the phone; uninstalling removes everything.
- **No analytics, no ads, no tracking.**
