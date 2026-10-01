import { FcmPushSender } from './push';

// FCM's replies, as firebase-admin returns them: "OK" overall, with each message's result inside.
const reply = { responses: [] as { success: boolean; error?: { code: string; message: string } }[] };
jest.mock('firebase-admin/app', () => ({ getApps: () => [{}], initializeApp: () => ({}) }));
jest.mock('firebase-admin/messaging', () => ({ getMessaging: () => ({ sendEachForMulticast: async () => reply }) }));

const ok = { success: true };
const fail = (code: string, message = 'details') => ({ success: false, error: { code, message } });
const message = { title: 't', body: 'b', data: {} };

describe('FcmPushSender', () => {
  const sender = new FcmPushSender();

  it('fails when nothing got through, with a reason the admin panel can show', async () => {
    reply.responses = [fail('app/invalid-credential', 'Could not load the default credentials')];
    await expect(sender.send(['a'], message)).rejects.toThrow('the server has no Google credentials for sending pushes');
  });

  it('returns uninstalled phones so they can be forgotten', async () => {
    reply.responses = [ok, fail('messaging/registration-token-not-registered')];
    await expect(sender.send(['a', 'b'], message)).resolves.toEqual(['b']);
    // All uninstalled is not an error: nobody is left to send to.
    reply.responses = [fail('messaging/registration-token-not-registered')];
    await expect(sender.send(['a'], message)).resolves.toEqual(['a']);
  });

  it('only warns when some got through', async () => {
    reply.responses = [ok, fail('messaging/message-rate-exceeded')];
    await expect(sender.send(['a', 'b'], message)).resolves.toEqual([]);
  });
});
