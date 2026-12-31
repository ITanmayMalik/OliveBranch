// Deployment entry point: keep callable names stable while implementations stay feature-scoped.
require("./src/firebaseAdminClient");
const friendInvites = require("./src/friendInvites");
exports.friendInviteCurrent = friendInvites.friendInviteCurrent;
exports.friendInviteCreate = friendInvites.friendInviteCreate;
exports.friendInviteClaim = friendInvites.friendInviteClaim;
Object.assign(exports, require("./src/messagingPeerAccess"));
Object.assign(exports, require("./src/adminAccounts"));
const publicAccounts = require("./src/publicAccounts");
exports.createPublicAccount = publicAccounts.createPublicAccount;
exports.syncAccountSummary = publicAccounts.syncAccountSummary;
Object.assign(exports, require("./src/organizationAccounts"));
Object.assign(exports, require("./src/accountDeletion"));
Object.assign(exports, require("./src/removedStaff"));
Object.assign(exports, require("./src/opaqueRecovery"));
Object.assign(exports, require("./src/safetyPlans"));
Object.assign(exports, require("./src/safetyConsultations"));
exports.safetyPlanOpen = require("./src/safetyPlanAccessLog").safetyPlanOpen;
Object.assign(exports, require("./src/supportTickets"));
const supportGroups = require("./src/supportGroups");
exports.safetySupportContact = supportGroups.safetySupportContact;
exports.safetySupportAdmin = supportGroups.safetySupportAdmin;
exports.conversationAddParticipant = supportGroups.conversationAddParticipant;
exports.conversationRemoveParticipant = supportGroups.conversationRemoveParticipant;
exports.conversationLeave = supportGroups.conversationLeave;
exports.conversationRequestStaff = supportGroups.conversationRequestStaff;
exports.staffSupportClose = supportGroups.staffSupportClose;
const staffShifts = require("./src/staffShifts");
exports.staffShift = staffShifts.staffShift;
exports.conversationStaffChoice = staffShifts.conversationStaffChoice;
exports.syncStaffShiftNotices = staffShifts.syncStaffShiftNotices;
const supportQueue = require("./src/supportQueue");
exports.assignSupportQueue = supportQueue.assignSupportQueue;
exports.supportQueueSweep = supportQueue.supportQueueSweep;
const supportTicketRepair = require("./src/supportTicketRepair");
exports.conversationPrepareKeys = supportTicketRepair.conversationPrepareKeys;
exports.supportTicketsPrepare = supportTicketRepair.supportTicketsPrepare;
exports.ticketOwnerNamesSweep = supportTicketRepair.ticketOwnerNamesSweep;
Object.assign(exports, require("./src/mediaTickets"));
const emergencies = require("./src/emergencyReports");
for (const [name, handler] of Object.entries(emergencies)) {
  if (name !== "canReadEmergencyMedia") exports[name] = handler;
}
Object.assign(exports, require("./src/emergencyResponse"));
Object.assign(exports, require("./src/emergencyPlanCopy"));
exports.encryptionSwitches = require("./src/encryptionSettings").encryptionSwitches;
const staffLocation = require("./src/staffLocation");
exports.emergencyLocationAccess = staffLocation.emergencyLocationAccess;
exports.staffLocationCleanup = staffLocation.staffLocationCleanup;
Object.assign(exports, require("./src/checkIns"));
Object.assign(exports, require("./src/connections"));
Object.assign(exports, require("./src/liveLocationExpiry"));
Object.assign(exports, require("./src/nutritionFoods"));
Object.assign(exports, require("./src/chatUnsend"));
exports.privateEntryCleanup = require("./src/privateEntryCleanup").privateEntryCleanup;
exports.conversationPrepareKeyChange = require("./src/conversationKeyPreparation").conversationPrepareKeyChange;
exports.chatKeyArchive = require("./src/chatKeyArchive").chatKeyArchive;
exports.chatDeviceKeyArchive = require("./src/chatKeyArchive").chatDeviceKeyArchive;
exports.conversationRestoreChatKey = require("./src/conversationKeyPreparation").conversationRestoreChatKey;
const syncInvalidations = require("./src/syncInvalidations");
Object.entries(syncInvalidations).filter(([name]) => name !== "_test" && name !== "invalidate")
    .forEach(([name, value]) => { exports[name] = value; });
Object.assign(exports, require("./src/pinGuard"));
const accountDevices = require("./src/accountDevices");
Object.entries(accountDevices).filter(([name]) => name !== "_test")
    .forEach(([name, value]) => { exports[name] = value; });
// Needs Identity Platform, so it is only deployed when switched on. See docs/SIGN-IN-ALERTS.md.
if (process.env.SIGN_IN_BLOCKING_FUNCTION === "on") Object.assign(exports, require("./src/signInAlerts"));
const emailNotifications = require("./src/emailNotifications");
Object.entries(emailNotifications).filter(([name]) => name !== "_test")
    .forEach(([name, value]) => { exports[name] = value; });

const {normalizedUsername, normalizedExistingUsername, normalizedRole, signInEmail,
  organizationEmailKey, isTemporaryEmail, validEmail, profileComplete, validPassword, text,
  protectedAccount, roleFromUser, defaultProfile} = require("./src/accountPolicy");
exports._test = {normalizedUsername, normalizedExistingUsername, normalizedRole, signInEmail,
  organizationEmailKey, isTemporaryEmail, validEmail, profileComplete, validPassword, text,
  protectedAccount, roleFromUser, defaultProfile, syncInvalidations: syncInvalidations._test};
