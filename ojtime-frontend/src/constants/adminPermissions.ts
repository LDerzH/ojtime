export const USER_DIRECTORY_PERMISSIONS = ['user.manage', 'user.role.assign', 'user.view']
export const AI_MANAGEMENT_PERMISSIONS = ['identity.teacher', 'identity.admin', 'system.setting']
export const USER_RISK_PERMISSIONS = ['pm.view', 'mute.view', 'mute.apply', 'mute.lift', 'ai.manage']

export const AUDIT_CENTER_PERMISSIONS = [
  'content.moderate',
  ...USER_RISK_PERMISSIONS,
  'system.sensitive',
  'paste.manage',
  'system.setting',
]
