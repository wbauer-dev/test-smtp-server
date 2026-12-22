import { hiddenRecipients, matchesQuery, MessageDetail, MessageSummary, messageUrl } from './messages';

const summary: MessageSummary = {
  id: '20261222-100000-000-0001',
  received: '2026-12-22T09:00:00Z',
  size: 100,
  from: 'Alice <alice@example.com>',
  to: ['Bob <bob@example.com>'],
  subject: 'Password reset',
  envelopeFrom: 'alice@example.com',
  envelopeTo: ['bob@example.com', 'audit@example.com'],
};

describe('matchesQuery', () => {
  it('matches subject, sender and recipients case-insensitively', () => {
    expect(matchesQuery(summary, 'RESET')).toBe(true);
    expect(matchesQuery(summary, 'alice')).toBe(true);
    expect(matchesQuery(summary, 'audit@')).toBe(true);
    expect(matchesQuery(summary, 'carol')).toBe(false);
  });

  it('matches everything for an empty query', () => {
    expect(matchesQuery(summary, '  ')).toBe(true);
  });
});

describe('hiddenRecipients', () => {
  it('returns envelope recipients missing from To and Cc', () => {
    const detail = { ...summary, cc: [], replyTo: [] } as unknown as MessageDetail;
    expect(hiddenRecipients(detail)).toEqual(['audit@example.com']);
  });
});

describe('messageUrl', () => {
  it('encodes the id', () => {
    expect(messageUrl('a/b')).toBe('/api/messages/a%2Fb');
  });
});
