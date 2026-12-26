"""Disposable SMTP receiver for the local CI stack. Never forwards mail."""
import re
import ssl
import threading
from email import policy
from email.parser import BytesParser
from pathlib import Path

from aiosmtpd.controller import Controller


class Inbox:
    async def handle_DATA(self, server, session, envelope):
        if envelope.mail_from != 'studio@example.invalid' or envelope.rcpt_tos != ['member@example.invalid']:
            return '550 Unexpected test address'
        msg = BytesParser(policy=policy.default).parsebytes(envelope.content)
        if msg['Subject'] == 'Studio administrator verification':
            match = re.search(r'administrator code is ([0-9]{6})\.', msg.get_content())
            if not match:
                return '550 Missing staff code'
            Path('/out/staff').write_text(match[1])
        if msg['Subject'] == 'Your studio sign-in code':
            match = re.search(r'Your code is ([0-9]{6})\.', msg.get_content())
            if not match:
                return '550 Missing sign-in code'
            Path('/out/code').write_text(match[1])
        return '250 Received'


tls = ssl.SSLContext(ssl.PROTOCOL_TLS_SERVER)
tls.load_cert_chain('/cert/server.crt', '/cert/server.key')
controller = Controller(Inbox(), hostname='0.0.0.0', port=2525,
                        tls_context=tls, require_starttls=True, auth_required=True,
                        auth_callback=lambda method, user, password:
                        user == b'ci' and password == b'ci-only')
controller.start()
threading.Event().wait()
