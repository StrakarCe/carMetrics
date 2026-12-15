import 'dart:async';

// ignore: deprecated_member_use
import 'package:flutter/material.dart';
import 'package:flutter/services.dart';

import 'telemetry_bridge.dart';

class MountProfilesScreen extends StatefulWidget {
  const MountProfilesScreen({
    super.key,
    required this.vehicleId,
    this.selectedId,
  });

  final String vehicleId;
  final String? selectedId;

  @override
  State<MountProfilesScreen> createState() => _MountProfilesScreenState();
}

class _MountProfilesScreenState extends State<MountProfilesScreen> {
  final _bridge = TelemetryBridge();
  List<MountProfile> _mounts = const [];
  bool _busy = false;
  String? _error;

  @override
  void initState() {
    super.initState();
    unawaited(_run(_reload));
  }

  Future<void> _reload() async {
    final mounts = await _bridge.listMounts(widget.vehicleId);
    if (mounted) setState(() => _mounts = mounts);
  }

  Future<void> _run(Future<void> Function() action) async {
    setState(() {
      _busy = true;
      _error = null;
    });
    try {
      await action();
    } on PlatformException catch (error) {
      if (mounted) {
        setState(
          () => _error = '${error.code}: ${error.message ?? 'Request failed'}',
        );
      }
    } on Object catch (error) {
      if (mounted) setState(() => _error = error.toString());
    } finally {
      if (mounted) setState(() => _busy = false);
    }
  }

  Future<void> _edit(MountProfile? mount) async {
    final input = await showDialog<_MountInput>(
      context: context,
      builder: (_) => _MountDialog(mount: mount),
    );
    if (!mounted || input == null) return;
    await _run(() async {
      await _bridge.saveMount(
        id: mount?.id,
        vehicleId: widget.vehicleId,
        name: input.name,
        quaternion: input.quaternion,
      );
      await _reload();
    });
  }

  Future<void> _delete(MountProfile mount) async {
    final confirmed = await showDialog<bool>(
      context: context,
      builder: (context) => AlertDialog(
        title: const Text('Delete mount?'),
        content: Text(
          'Delete ${mount.name}? Existing trips retain their saved orientation.',
        ),
        actions: [
          TextButton(
            onPressed: () => Navigator.pop(context, false),
            child: const Text('Cancel'),
          ),
          FilledButton(
            onPressed: () => Navigator.pop(context, true),
            child: const Text('Delete'),
          ),
        ],
      ),
    );
    if (!mounted || confirmed != true) return;
    await _run(() async {
      await _bridge.deleteMount(mount.id);
      await _reload();
    });
  }

  @override
  Widget build(BuildContext context) => Scaffold(
    appBar: AppBar(title: const Text('Mount profiles')),
    floatingActionButton: FloatingActionButton.extended(
      onPressed: _busy ? null : () => unawaited(_edit(null)),
      icon: const Icon(Icons.add),
      label: const Text('Add mount'),
    ),
    body: ListView(
      padding: const EdgeInsets.all(16),
      children: [
        const Text(
          'Enter a known phone-to-vehicle rotation. Calibration and calculated vehicle-frame '
          'measurements are not yet integrated; an incorrect rotation gives incorrect results.',
        ),
        if (_error != null)
          Text(
            _error!,
            style: TextStyle(color: Theme.of(context).colorScheme.error),
          ),
        if (_busy) const LinearProgressIndicator(),
        Card(
          child: ListTile(
            title: const Text('No mount selected'),
            selected: widget.selectedId == null,
            onTap: _busy ? null : () => Navigator.of(context).pop(''),
          ),
        ),
        for (final mount in _mounts)
          Card(
            child: ListTile(
              title: Text(mount.name),
              subtitle: Text('w, x, y, z: ${mount.quaternion.join(', ')}'),
              selected: widget.selectedId == mount.id,
              onTap: _busy ? null : () => Navigator.of(context).pop(mount.id),
              trailing: Row(
                mainAxisSize: MainAxisSize.min,
                children: [
                  IconButton(
                    tooltip: 'Edit ${mount.name}',
                    onPressed: _busy ? null : () => unawaited(_edit(mount)),
                    icon: const Icon(Icons.edit),
                  ),
                  IconButton(
                    tooltip: 'Delete ${mount.name}',
                    onPressed: _busy ? null : () => unawaited(_delete(mount)),
                    icon: const Icon(Icons.delete_outline),
                  ),
                ],
              ),
            ),
          ),
        const SizedBox(height: 80),
      ],
    ),
  );
}

class _MountInput {
  const _MountInput(this.name, this.quaternion);
  final String name;
  final List<double> quaternion;
}

class _MountDialog extends StatefulWidget {
  const _MountDialog({required this.mount});
  final MountProfile? mount;

  @override
  State<_MountDialog> createState() => _MountDialogState();
}

class _MountDialogState extends State<_MountDialog> {
  final _formKey = GlobalKey<FormState>();
  late final TextEditingController _name;
  late final List<TextEditingController> _components;

  @override
  void initState() {
    super.initState();
    _name = TextEditingController(text: widget.mount?.name ?? '');
    _components = List.generate(
      4,
      (index) => TextEditingController(
        text: widget.mount?.quaternion[index].toString() ?? '',
      ),
    );
  }

  @override
  void dispose() {
    _name.dispose();
    for (final controller in _components) {
      controller.dispose();
    }
    super.dispose();
  }

  @override
  Widget build(BuildContext context) => AlertDialog(
    title: Text(widget.mount == null ? 'Add mount' : 'Edit mount'),
    content: SingleChildScrollView(
      child: Form(
        key: _formKey,
        child: Column(
          mainAxisSize: MainAxisSize.min,
          children: [
            const Text(
              'Quaternion rotating phone axes into vehicle axes: X forward, Y left, Z up.',
            ),
            TextFormField(
              controller: _name,
              maxLength: 80,
              decoration: const InputDecoration(labelText: 'Name'),
              validator: (value) => value == null || value.trim().isEmpty
                  ? 'Enter a mount name'
                  : null,
            ),
            for (var index = 0; index < 4; index++)
              TextFormField(
                controller: _components[index],
                keyboardType: const TextInputType.numberWithOptions(
                  decimal: true,
                  signed: true,
                ),
                decoration: InputDecoration(
                  labelText: ['w', 'x', 'y', 'z'][index],
                ),
                validator: (value) {
                  final number = double.tryParse(value ?? '');
                  return number == null || !number.isFinite
                      ? 'Enter a finite number'
                      : null;
                },
              ),
          ],
        ),
      ),
    ),
    actions: [
      TextButton(
        onPressed: () => Navigator.pop(context),
        child: const Text('Cancel'),
      ),
      FilledButton(
        onPressed: () {
          if (_formKey.currentState!.validate()) {
            Navigator.pop(
              context,
              _MountInput(
                _name.text.trim(),
                _components.map((c) => double.parse(c.text)).toList(),
              ),
            );
          }
        },
        child: const Text('Save'),
      ),
    ],
  );
}
