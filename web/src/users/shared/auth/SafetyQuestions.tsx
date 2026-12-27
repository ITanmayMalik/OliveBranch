// New User accounts: the optional questions that shape the safety plan, worded and saved the same as in the phone app.
import { Car, Heart, Globe, Shield, Users, Wallet } from "lucide-react";
import type { SafetyIntake } from "../../../domain/DomainModels";

const NOT_SAID = ["PREFER_NOT_TO_SAY", "Prefer not to say"] as const;
const QUESTIONS = [
  { key: "abuseTypes", title: "Type of abuse", tint: "olive", Icon: Shield, options: [
    ["PHYSICAL", "Physical abuse"], ["EMOTIONAL_OR_PSYCHOLOGICAL", "Emotional, verbal, or psychological abuse"], ["FINANCIAL", "Financial or economic abuse"],
    ["DIGITAL_OR_STALKING", "Digital abuse, monitoring, or stalking"], ["SEXUAL", "Sexual abuse or coercion"], ["CULTURAL_OR_IMMIGRATION", "Cultural, spiritual, or immigration-status abuse"]] },
  { key: "immigrationStatus", title: "Immigration status", tint: "sky", Icon: Globe, options: [NOT_SAID,
    ["CITIZEN", "Citizen"], ["PERMANENT_RESIDENT", "Permanent resident"], ["TEMPORARY_OR_SPONSORED", "Work, study, visitor, or sponsored permit"],
    ["REFUGEE_OR_CLAIMANT", "Refugee or claimant"], ["UNDOCUMENTED_OR_UNCERTAIN", "Undocumented or unsure of status"]] },
  { key: "dependants", title: "Who is leaving with you?", tint: "clay", Icon: Users, options: [
    ["CHILDREN", "Children"], ["ELDER_OR_ADULT_DEPENDANT", "Elderly or adult dependant"], ["PETS", "Pets or assistance animals"]] },
  { key: "financialSituation", title: "Access to money", tint: "gold", Icon: Wallet, options: [NOT_SAID,
    ["INDEPENDENT", "I have my own money or account"], ["SHARED_OR_MONITORED", "Accounts are shared or monitored"], ["NO_INDEPENDENT_ACCESS", "No independent access to money"]] },
  { key: "transportSituation", title: "Transportation", tint: "teal", Icon: Car, options: [NOT_SAID,
    ["OWN_VEHICLE", "Own or primary vehicle"], ["PUBLIC_TRANSIT", "Public transit or walking"], ["NEEDS_RIDE_SUPPORT", "Need a ride from a trusted contact or service"]] },
  { key: "circumstances", title: "Legal, health and housing", tint: "plum", Icon: Heart, options: [
    ["LEGAL_OR_COURT_ORDERS", "Active court, custody, or protection orders"], ["MARRIAGE_OR_PARENTING", "Marriage, separation, or parenting records needed"],
    ["PRESCRIPTIONS_OR_MEDICAL", "Regular prescriptions or ongoing medical care"], ["SHARED_LEASE_OR_MORTGAGE", "Shared lease, rental, or mortgage obligations"]] },
] as const;

export const emptyIntake = (): SafetyIntake => ({
  completed: false, abuseTypes: [], immigrationStatus: "PREFER_NOT_TO_SAY", dependants: [],
  financialSituation: "PREFER_NOT_TO_SAY", transportSituation: "PREFER_NOT_TO_SAY", circumstances: [],
});

export function SafetyQuestions({ value, onChange }: { value: SafetyIntake; onChange: (next: SafetyIntake) => void }) {
  return (
    <div className="safety-questions">
      <p>Optional and private. Change it anytime.</p>
      {QUESTIONS.map(({ key, title, tint, Icon, options }) => {
        const answer = value[key];
        const many = Array.isArray(answer);
        return (
          <fieldset key={key}>
            <legend><span data-tint={tint}><Icon size={21} aria-hidden="true" /></span>{title}</legend>
            <p>{many ? "Choose any that apply." : "Choose one."}</p>
            <div className="setup-group question-options">
              {options.map(([id, label]) => (
                <label key={id}>
                  <input type={many ? "checkbox" : "radio"} name={key} checked={many ? answer.includes(id) : answer === id}
                    onChange={() => onChange({ ...value, [key]: !many ? id : answer.includes(id) ? answer.filter((other) => other !== id) : [...answer, id].sort() })} />
                  <span>{label}</span>
                </label>
              ))}
            </div>
          </fieldset>
        );
      })}
    </div>
  );
}
