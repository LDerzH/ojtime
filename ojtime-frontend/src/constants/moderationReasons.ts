import type { MuteScopeKey } from '@/types/api'

export const moderationReasons = {
  awardReject: [
    { label: '申请信息不全', text: '请按证书或官方公示填写赛事、获奖年份、成绩分数、奖项和证书编号后重新提交。' },
    { label: '信息与证明不一致', text: '申请信息与证明材料不一致。请核对获奖人、赛事、成绩、奖项和证书编号后重新提交。' },
    { label: '证明无法核验', text: '现有材料无法核验获奖信息。请上传清晰完整的证书，或提供可打开的官方公示链接。' },
  ],
  awardRevoke: [
    { label: '获奖信息有误', text: '复核发现认证信息与证书或官方公示不一致，现撤销认证。请更正信息后重新申请。' },
    { label: '官方结果变更', text: '官方获奖结果已更新，原证明不再适用。请按最新官方结果重新提交。' },
    { label: '证明无法核验', text: '复核时无法通过现有材料确认获奖信息，现撤销认证。请补充可核验的证明后重新申请。' },
  ],
  solution: [
    { label: '缺少解题思路', text: '目前只有代码。请补充解题思路、关键步骤和复杂度分析后重新提交。' },
    { label: '排版需要调整', text: '请按思路和步骤分段，把完整代码放进 Markdown 代码块，再重新提交。' },
    { label: '正确性待说明', text: '请补充算法正确性说明，尤其是边界情况，并核对示例和代码的结果。' },
    { label: '缺少来源说明', text: '请注明参考资料或原作者，并补充自己的理解与推导后重新提交。' },
  ],
  realname: [
    { label: '姓名不一致', text: '提交的姓名与可核对的信息不一致。请填写本人真实姓名后重新提交。' },
    { label: '姓名格式有误', text: '请填写完整的真实姓名，去掉昵称、编号及额外说明后重新提交。' },
    { label: '身份无法核验', text: '当前信息不足以确认身份。请联系任课教师核对登记信息后重新提交。' },
  ],
  avatar: [
    { label: '不适宜图像', text: '头像含有不适合公开展示的图像，请更换后重新上传。' },
    { label: '含隐私信息', text: '头像含有可辨认的个人信息，请更换不含隐私信息的图片。' },
    { label: '冒用身份', text: '头像容易造成身份误认，请更换为符合站点规则的图片。' },
  ],
  badge: [
    { label: '图文不符合规则', text: '徽章中的文字或图像不符合站点展示规则，请修改后重新申请。' },
    { label: '图片不清晰', text: '徽章图案在实际显示尺寸下难以辨认，请简化设计或上传更清晰的图片。' },
    { label: '缺少使用授权', text: '暂时无法核实所用素材的授权，请改用原创或已获授权的素材后重新申请。' },
  ],
  antiAiMark: [
    { label: '核实使用 AI 代码', text: '复核提交记录后，确认本次提交使用了不符合要求的 AI 生成代码。' },
    { label: '违反独立作答要求', text: '经复核，本次提交使用 AI 代写代码，违反了本次任务的独立作答要求。' },
  ],
  antiAiRevoke: [
    { label: '证据不足', text: '复核后，现有材料不足以认定本次提交使用了违规 AI 代码，撤销本次处罚。' },
    { label: '误判', text: '复核确认原判定有误，撤销本次处罚。' },
    { label: '规则不适用', text: '复核确认本次提交不适用原处罚所依据的规则，撤销本次处罚。' },
  ],
  contentReject: [
    { label: '攻击或骚扰', text: '内容含有针对他人的辱骂、攻击或骚扰。请调整措辞，避免攻击个人。' },
    { label: '广告或引流', text: '内容包含与交流无关的广告或引流信息，违反社区规则。' },
    { label: '泄露个人信息', text: '内容含有未经许可公开的个人信息。请删除相关信息后再发布。' },
  ],
  reportIgnore: [
    { label: '未发现违规', text: '已核查原内容及上下文，未发现违反社区规则的情况，保留原内容。' },
    { label: '证据不足', text: '现有信息不足以确认举报所述问题。本次结案，如有补充证据可再次举报。' },
    { label: '问题已处理', text: '举报涉及的问题此前已处理，本次结案。' },
  ],
  reportWarn: [
    { label: '措辞不当', text: '内容含有不当措辞，请避免针对他人的攻击，下次发言时就事论事。' },
    { label: '偏离讨论主题', text: '请将后续发言与当前主题关联，并避免重复发送无关内容。' },
  ],
  reportDelete: [
    { label: '人身攻击', text: '内容含有人身攻击或骚扰，违反社区规则，已删除。' },
    { label: '泄露隐私', text: '内容含有未经许可公开的个人信息，已删除。' },
    { label: '广告或刷屏', text: '内容属于广告、引流或重复刷屏，已删除。' },
  ],
}

export interface ReasonPreset {
  label: string
  text: string
}

export const muteScopeLabels: Record<MuteScopeKey, string> = {
  post: '发帖 / 回复',
  solution: '发布题解 / 回复',
  record: '提交评测',
  pm: '发送私信',
}

const muteReasons: Record<MuteScopeKey, ReasonPreset[]> = {
  post: [
    { label: '攻击或骚扰', text: '因发布针对他人的辱骂、攻击或骚扰内容，已按社区规则限制发言。' },
    { label: '重复刷屏', text: '因反复发布相同或无关内容，影响正常交流，已限制发言。' },
    { label: '发布违规内容', text: '因发布违反社区规则的内容，已限制发言。请在恢复发言后遵守社区规则。' },
  ],
  solution: [
    { label: '抄袭题解', text: '核查发现题解未经授权或未注明来源地转载他人内容，已限制发布及回复题解。' },
    { label: '反复发布无关内容', text: '因多次在题解区发布广告或与题目无关的内容，已限制发布及回复题解。' },
    { label: '公开受限题解', text: '因在规则禁止公开的时段发布题目解法，已限制发布及回复题解。' },
  ],
  record: [
    { label: '违规评测提交', text: '因提交评测时违反独立作答要求，已限制提交评测。' },
    { label: '评测刷量', text: '因反复发起大量无关评测，影响评测服务使用，已限制提交评测。' },
  ],
  pm: [
    { label: '私信骚扰', text: '因通过私信发送辱骂、威胁或骚扰内容，已限制发送私信。' },
    { label: '群发广告', text: '因通过私信反复发送广告或引流信息，已限制发送私信。' },
  ],
}

export function muteReasonPresets(scopes: MuteScopeKey[]): ReasonPreset[] {
  return scopes.flatMap(scope => muteReasons[scope].map(preset => ({
    label: scopes.length > 1 ? `${muteScopeLabels[scope]} · ${preset.label}` : preset.label,
    text: preset.text,
  })))
}
