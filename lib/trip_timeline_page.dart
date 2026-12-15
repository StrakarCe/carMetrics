import 'dart:async';

// ignore: deprecated_member_use
import 'package:flutter/material.dart';
import 'package:flutter/services.dart';

import 'telemetry_bridge.dart';

class TripTimelineScreen extends StatefulWidget {
  const TripTimelineScreen({super.key, required this.tripId});

  final String tripId;

  @override
  State<TripTimelineScreen> createState() => _TripTimelineScreenState();
}

class _TripTimelineScreenState extends State<TripTimelineScreen> {
  final _bridge = TelemetryBridge();
  final List<TimelineEntry?> _starts = [null];
  TripTimelinePage? _page;
  int _index = 0;
  bool _loading = false;
  String? _error;

  @override
  void initState() {
    super.initState();
    unawaited(_load(0, null));
  }

  Future<void> _load(int index, TimelineEntry? after) async {
    if (_loading) return;
    setState(() {
      _loading = true;
      _error = null;
    });
    try {
      final page = await _bridge.getTripTimeline(widget.tripId, after: after);
      if (!mounted) return;
      setState(() {
        if (index >= _starts.length) {
          _starts.add(after);
        } else {
          _starts[index] = after;
          _starts.removeRange(index + 1, _starts.length);
        }
        _page = page;
        _index = index;
      });
    } on PlatformException catch (error) {
      if (mounted)
        setState(
          () => _error = '${error.code}: ${error.message ?? 'Timeline failed'}',
        );
    } on Object catch (error) {
      if (mounted) setState(() => _error = error.toString());
    } finally {
      if (mounted) setState(() => _loading = false);
    }
  }

  @override
  Widget build(BuildContext context) {
    final page = _page;
    return Scaffold(
      appBar: AppBar(title: const Text('Synchronized timeline')),
      body: ListView(
        padding: const EdgeInsets.all(16),
        children: [
          const Text(
            'Raw GPS, accelerometer, gyroscope and gravity records share a monotonic timeline. '
            'Sensor vectors show their first three components; no values are interpolated.',
          ),
          if (_error != null)
            Text(
              _error!,
              style: TextStyle(color: Theme.of(context).colorScheme.error),
            ),
          if (_loading) const LinearProgressIndicator(),
          if (page != null) ...[
            Row(
              children: [
                TextButton(
                  onPressed: _loading || _index == 0
                      ? null
                      : () => unawaited(_load(_index - 1, _starts[_index - 1])),
                  child: const Text('Previous'),
                ),
                Expanded(child: Center(child: Text('Page ${_index + 1}'))),
                TextButton(
                  onPressed: _loading || !page.hasMore || page.rows.isEmpty
                      ? null
                      : () => unawaited(_load(_index + 1, page.rows.last)),
                  child: const Text('Next'),
                ),
              ],
            ),
            if (page.rows.isEmpty)
              const Text('No recorded GPS or IMU samples.'),
            for (final entry in page.rows) _TimelineCard(entry: entry),
          ],
        ],
      ),
    );
  }
}

class _TimelineCard extends StatelessWidget {
  const _TimelineCard({required this.entry});

  final TimelineEntry entry;

  @override
  Widget build(BuildContext context) {
    String number(double? value) =>
        value == null ? 'unavailable' : value.toStringAsFixed(3);
    String coordinate(double? value) =>
        value == null ? 'unavailable' : value.toStringAsFixed(6);
    final title = entry.source == 1
        ? 'GPS'
        : switch (entry.sensorType) {
            1 => 'Accelerometer (m/s²)',
            4 => 'Gyroscope (rad/s)',
            9 => 'Gravity (m/s²)',
            _ => 'Sensor',
          };
    final details = entry.source == 1
        ? 'Latitude ${coordinate(entry.latitude)}, longitude ${coordinate(entry.longitude)}\n'
              'Speed ${number(entry.speedMps)} m/s · horizontal accuracy ${number(entry.accuracy)} m'
        : 'x ${number(entry.x)}, y ${number(entry.y)}, z ${number(entry.z)}\n'
              'Accuracy status ${number(entry.accuracy)} · ${entry.sensorKey}';
    return Card(
      child: ListTile(
        title: Text(
          '${(entry.offsetNs / 1000000000).toStringAsFixed(3)} s · $title',
        ),
        subtitle: Text(details),
      ),
    );
  }
}
