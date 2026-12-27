"""Saves the Kafka broker's view of order-events next to the other evidence; stdlib only.

- topic layout (3 partitions, 1 replica on the single node)
- consumer group bookstore-order-processor: committed offsets and LAG (0 = all consumed)
- the raw messages: key = user ID, value = order JSON written by the producer
- optional: producer/consumer lines from the backend log (start it with LOGGING_FILE_NAME set)
"""
import argparse
import re
import subprocess
from pathlib import Path

ROOT = Path(__file__).resolve().parents[1]
CONTAINER = 'bookstore-assignment5-kafka'
BOOTSTRAP = ['--bootstrap-server', 'localhost:9092']
SECTIONS = [
    ('kafka-topics.sh --describe：order-events 的分区布局',
     ['kafka-topics.sh', *BOOTSTRAP, '--describe', '--topic', 'order-events']),
    ('kafka-consumer-groups.sh --describe：消费组提交的位移（LAG=0 表示消息均已被 @KafkaListener 消费）',
     ['kafka-consumer-groups.sh', *BOOTSTRAP, '--describe', '--group', 'bookstore-order-processor']),
    ('kafka-console-consumer.sh：topic 中的原始消息（Partition / Offset / Key=用户ID / Value=订单 JSON）',
     ['kafka-console-consumer.sh', *BOOTSTRAP, '--topic', 'order-events', '--from-beginning', '--timeout-ms', '6000',
      '--property', 'print.timestamp=true', '--property', 'print.partition=true',
      '--property', 'print.offset=true', '--property', 'print.key=true']),
]
LOG_PATTERN = re.compile(r'Produced order event|Consumed order event|queueId=|partitions assigned|Kafka producer ready')


def run(command):
    result = subprocess.run(['docker', 'exec', CONTAINER, f'/opt/kafka/bin/{command[0]}', *command[1:]],
                            capture_output=True, text=True, encoding='utf-8')
    # The console consumer ends with a TimeoutException on stderr by design; keep only its summary line.
    noise = ('TimeoutException', 'at org.apache', 'at kafka.', 'at java.', 'ERROR Error processing message')
    stderr = [line for line in result.stderr.splitlines() if line.strip() and not any(n in line for n in noise)]
    return '\n'.join([result.stdout.rstrip(), *stderr]).strip()


def main():
    parser = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
    parser.add_argument('--output', type=Path, default=ROOT / 'docs/evidence/kafka-broker-state.txt')
    parser.add_argument('--backend-log', type=Path, help='backend log file written via LOGGING_FILE_NAME')
    args = parser.parse_args()

    parts = []
    for title, command in SECTIONS:
        parts.append(f'### {title}\n$ {" ".join(command)}\n{run(command)}\n')
    args.output.parent.mkdir(parents=True, exist_ok=True)
    args.output.write_text('\n'.join(parts), encoding='utf-8')
    print(f'saved {args.output}')

    if args.backend_log:
        lines = [line for line in args.backend_log.read_text(encoding='utf-8', errors='replace').splitlines()
                 if LOG_PATTERN.search(line)]
        target = args.output.parent / 'backend-log-excerpt.txt'
        target.write_text('\n'.join(lines) + '\n', encoding='utf-8')
        print(f'saved {target} ({len(lines)} lines)')


if __name__ == '__main__':
    main()
