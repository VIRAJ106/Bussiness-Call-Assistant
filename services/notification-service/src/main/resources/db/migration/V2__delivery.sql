ALTER TABLE notifications ADD COLUMN claimed_at timestamptz;
ALTER TABLE notifications ADD COLUMN claim_id uuid;
INSERT INTO templates(id, channel, name, body, variables) VALUES
 ('commitment_failed', 'sms', 'Order unavailable',
  'Your order could not be confirmed. Please contact the shop for current availability.', '[]'),
 ('reminder', 'sms', 'Reminder', 'Reminder from your shop. {{message}}', '["message"]'),
 ('reminder_whatsapp', 'whatsapp', 'Reminder', 'Reminder from your shop. {{message}}', '["message"]');
