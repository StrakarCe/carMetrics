import 'dart:async';

// ignore: deprecated_member_use
import 'package:flutter/material.dart';
import 'package:flutter/services.dart';

import 'telemetry_bridge.dart';

class VehicleProfilesScreen extends StatefulWidget {
  const VehicleProfilesScreen({super.key, this.selectedId});

  final String? selectedId;

  @override
  State<VehicleProfilesScreen> createState() => _VehicleProfilesScreenState();
}

class _VehicleProfilesScreenState extends State<VehicleProfilesScreen> {
  final _bridge = TelemetryBridge();
  List<VehicleProfile> _vehicles = const [];
  bool _busy = false;
  String? _error;

  @override
  void initState() {
    super.initState();
    unawaited(_run(_reload));
  }

  Future<void> _reload() async {
    final vehicles = await _bridge.listVehicles();
    if (mounted) setState(() => _vehicles = vehicles);
  }

  Future<void> _run(Future<void> Function() action) async {
    setState(() {
      _busy = true;
      _error = null;
    });
    try {
      await action();
    } on PlatformException catch (error) {
      if (mounted)
        setState(
          () => _error = '${error.code}: ${error.message ?? 'Request failed'}',
        );
    } on Object catch (error) {
      if (mounted) setState(() => _error = error.toString());
    } finally {
      if (mounted) setState(() => _busy = false);
    }
  }

  Future<void> _edit(VehicleProfile? vehicle) async {
    final input = await showDialog<_VehicleInput>(
      context: context,
      builder: (_) => _VehicleDialog(vehicle: vehicle),
    );
    if (!mounted || input == null) return;
    await _run(() async {
      await _bridge.saveVehicle(
        id: vehicle?.id,
        name: input.name,
        kind: input.kind,
      );
      await _reload();
    });
  }

  Future<void> _delete(VehicleProfile vehicle) async {
    final confirmed = await showDialog<bool>(
      context: context,
      builder: (dialogContext) => AlertDialog(
        title: const Text('Delete vehicle?'),
        content: Text(
          'Delete ${vehicle.name}? Existing trips retain the vehicle name recorded at the time.',
        ),
        actions: [
          TextButton(
            onPressed: () => Navigator.of(dialogContext).pop(false),
            child: const Text('Cancel'),
          ),
          FilledButton(
            onPressed: () => Navigator.of(dialogContext).pop(true),
            child: const Text('Delete'),
          ),
        ],
      ),
    );
    if (!mounted || confirmed != true) return;
    await _run(() async {
      await _bridge.deleteVehicle(vehicle.id);
      await _reload();
    });
  }

  @override
  Widget build(BuildContext context) {
    return Scaffold(
      appBar: AppBar(
        title: const Text('Vehicle profiles'),
        actions: [
          IconButton(
            tooltip: 'Refresh vehicles',
            onPressed: _busy ? null : () => unawaited(_run(_reload)),
            icon: const Icon(Icons.refresh),
          ),
        ],
      ),
      floatingActionButton: FloatingActionButton.extended(
        onPressed: _busy ? null : () => unawaited(_edit(null)),
        icon: const Icon(Icons.add),
        label: const Text('Add vehicle'),
      ),
      body: ListView(
        padding: const EdgeInsets.all(16),
        children: [
          if (_error != null)
            Card(
              color: Theme.of(context).colorScheme.errorContainer,
              child: Padding(
                padding: const EdgeInsets.all(16),
                child: Text(_error!),
              ),
            ),
          if (_busy) const LinearProgressIndicator(),
          Card(
            child: ListTile(
              title: const Text('No vehicle selected'),
              selected: widget.selectedId == null,
              onTap: _busy ? null : () => Navigator.of(context).pop(''),
            ),
          ),
          for (final vehicle in _vehicles)
            Card(
              child: ListTile(
                title: Text(vehicle.name),
                subtitle: Text(vehicle.kind == 'car' ? 'Car' : 'Motorcycle'),
                selected: widget.selectedId == vehicle.id,
                onTap: _busy
                    ? null
                    : () => Navigator.of(context).pop(vehicle.id),
                trailing: Row(
                  mainAxisSize: MainAxisSize.min,
                  children: [
                    IconButton(
                      tooltip: 'Edit ${vehicle.name}',
                      onPressed: _busy ? null : () => unawaited(_edit(vehicle)),
                      icon: const Icon(Icons.edit),
                    ),
                    IconButton(
                      tooltip: 'Delete ${vehicle.name}',
                      onPressed: _busy
                          ? null
                          : () => unawaited(_delete(vehicle)),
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
}

class _VehicleInput {
  const _VehicleInput(this.name, this.kind);

  final String name;
  final String kind;
}

class _VehicleDialog extends StatefulWidget {
  const _VehicleDialog({required this.vehicle});

  final VehicleProfile? vehicle;

  @override
  State<_VehicleDialog> createState() => _VehicleDialogState();
}

class _VehicleDialogState extends State<_VehicleDialog> {
  final _formKey = GlobalKey<FormState>();
  late final TextEditingController _controller;
  late String _kind;

  @override
  void initState() {
    super.initState();
    _controller = TextEditingController(text: widget.vehicle?.name ?? '');
    _kind = widget.vehicle?.kind ?? 'car';
  }

  @override
  void dispose() {
    _controller.dispose();
    super.dispose();
  }

  @override
  Widget build(BuildContext context) {
    return AlertDialog(
      title: Text(widget.vehicle == null ? 'Add vehicle' : 'Edit vehicle'),
      content: SingleChildScrollView(
        child: Form(
          key: _formKey,
          child: Column(
            mainAxisSize: MainAxisSize.min,
            children: [
              TextFormField(
                controller: _controller,
                maxLength: 80,
                autofocus: true,
                decoration: const InputDecoration(labelText: 'Name'),
                validator: (value) => value == null || value.trim().isEmpty
                    ? 'Enter a vehicle name'
                    : null,
              ),
              DropdownButtonFormField<String>(
                initialValue: _kind,
                decoration: const InputDecoration(labelText: 'Vehicle type'),
                items: const [
                  DropdownMenuItem(value: 'car', child: Text('Car')),
                  DropdownMenuItem(
                    value: 'motorcycle',
                    child: Text('Motorcycle'),
                  ),
                ],
                onChanged: (value) {
                  if (value != null) setState(() => _kind = value);
                },
              ),
            ],
          ),
        ),
      ),
      actions: [
        TextButton(
          onPressed: () => Navigator.of(context).pop(),
          child: const Text('Cancel'),
        ),
        FilledButton(
          onPressed: () {
            if (_formKey.currentState!.validate()) {
              Navigator.of(context)
                  .pop(_VehicleInput(_controller.text.trim(), _kind));
            }
          },
          child: const Text('Save'),
        ),
      ],
    );
  }
}
