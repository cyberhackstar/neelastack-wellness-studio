FROM python:3.12-slim
RUN pip install --no-cache-dir aiosmtpd==1.4.6
COPY mailbox.py /
CMD ["python", "/mailbox.py"]
