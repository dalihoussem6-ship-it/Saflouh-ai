# Enable SAFLOUH account memory with Supabase (Free)

This feature uses Supabase Auth and Postgres Row Level Security. The application does not store conversation history until Supabase is configured and the user signs in.

## 1. Create a Supabase project

Create one project on the Supabase Free plan. The current Free plan includes a 500 MB database and 50,000 monthly active users; free projects may pause after one week of inactivity. Check the live pricing page before relying on limits: https://supabase.com/pricing

Do not add a payment method or upgrade plan for this setup.

## 2. Create the conversation table

In Supabase Dashboard, open **SQL Editor**, create a new query, and run the complete SQL in:

`supabase/migrations/202612300001_conversations.sql`

The migration enables RLS, removes access for the anonymous role, and restricts each authenticated user to rows whose `user_id` matches `auth.uid()`.

## 3. Configure email authentication

In **Authentication > Providers**, enable Email. For the first test, keep email confirmation enabled and configure the allowed redirect/site URL for the deployed SAFLOUH website. Users must confirm their email before password sign-in when confirmation is enabled.

## 4. Enable Google sign-in

1. In Google Cloud Console, create an OAuth Client ID with application type **Web application**.
2. Add this exact Authorized redirect URI to the Google OAuth client:
   `https://vugezmjtircxxcctcdhn.supabase.co/auth/v1/callback`
3. In Supabase, open **Authentication > Providers > Google**, enable Google, and paste the Google Client ID and Client Secret. Save.
4. In Supabase **Authentication > URL Configuration**, set the Site URL to:
   `https://saflouh-ai.onrender.com`
   Add `https://saflouh-ai.onrender.com/**` to the Redirect URLs allow list.
5. Redeploy the Render service after saving the provider settings if needed.

The app requests the Google OAuth URL on the server, validates the returned access token with Supabase Auth, and stores the resulting user session in the same account-memory flow as email sign-in. Never put the Google Client Secret in GitHub or in browser code.

## 5. Add server environment variables

In Render, open the SAFLOUH Web Service > Environment and add:

- `SUPABASE_URL`: Project URL from Supabase Project Settings > API.
- `SUPABASE_ANON_KEY`: the project's **publishable** key (or legacy anon key) from the same page.

These values are used by the server-side auth client. Never place a Supabase secret/service-role key in the browser, Android app, GitHub repository, or these environment variables.

Keep existing AI provider keys (such as `GROQ_API_KEY`, `OPENAI_API_KEY`, and optional `ANTHROPIC_API_KEY`) as they are. Save the environment changes and redeploy the Render service.

## 6. Verify

After deployment, open `/api/health`. The response should show `capabilities.accountMemory: true`.

The SAFLOUH page will then show the account panel. Create an account, confirm the email if requested, and sign in. The latest conversation is restored when the same account signs in on another device. Android's native wake-word service receives the active account token and conversation identifier through the app's private JavaScript bridge.

## Important limitations

- Free projects can pause after inactivity and have no automatic database backups in the Free plan.
- Account memory is available only after the SQL migration and Render environment variables are configured.
- Do not use the Supabase service-role key for this feature; user-scoped JWT plus RLS is intentional.
