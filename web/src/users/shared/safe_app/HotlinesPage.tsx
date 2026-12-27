import { useState } from "react";
import { Clock, ExternalLink, Globe, House, MapPin, Phone, PhoneCall, RotateCcw } from "lucide-react";
import { Button, Empty } from "../../../components/SharedComponents";
import resources from "../../../domain/hotline-resources.json";
import { useSession } from "../../../session/SessionProvider";
import { homeRegionOf, regions, searchText } from "./hotlineRegions";
import "./hotlines-calm.css";

const isAlwaysOpen = (hours?: string) => /^\s*24\s*\/\s*7\s*$/i.test(hours ?? "");

export default function HotlinesPage() {
  const { profile } = useSession();
  const homeRegion = homeRegionOf(profile);
  const [region, setRegion] = useState(homeRegion);
  const [city, setCity] = useState("");
  const [group, setGroup] = useState("");
  const [search, setSearch] = useState("");

  const regionalResources = resources.filter((resource) => !region || resource.region === region);
  const cities = [...new Set(regionalResources.map((resource) => resource.city))]
    .sort((first, second) => first.localeCompare(second));
  const term = searchText(search);
  const digits = /^[+\d() -]+$/.test(term) ? term.replace(/\D/g, "") : "";
  const visible = regionalResources.filter((resource) =>
    (!city || resource.city === city) &&
    (!group || resource.group === group) &&
    (!term || searchText([
      resource.name, resource.description, resource.city, regions[resource.region], resource.phone,
    ].join(" ")).includes(term) || (digits && resource.phone.replace(/\D/g, "").includes(digits))),
  );

  const hasFilters = Boolean(region || city || group || search.trim());
  const clearFilters = () => {
    setRegion("");
    setCity("");
    setGroup("");
    setSearch("");
  };

  return (
    <section className="safe-feature-page hotlines-page">
      <div className="panel hotline-top">
        <div className="hotline-title">
          <span className="hotline-kind-icon hotline-title-icon" aria-hidden="true"><PhoneCall size={22} /></span>
          <h2>Support hotlines and shelters</h2>
        </div>
        <div className="hotline-quick">
          <a className="button danger hotline-emergency" href="tel:911"><Phone size={19} aria-hidden="true" /> Emergency services (911)</a>
          <a className="button outline" href="tel:211"><Phone size={17} aria-hidden="true" /> 211 Canada</a>
          <a className="button outline" href="https://www.canada.ca/en/women-gender-equality/gender-based-violence/get-help-now.html" target="_blank" rel="noopener noreferrer">
            <ExternalLink size={17} aria-hidden="true" /> Canada help directory
          </a>
          <a className="button outline" href="https://sheltersafe.ca/" target="_blank" rel="noopener noreferrer">
            <ExternalLink size={17} aria-hidden="true" /> ShelterSafe
          </a>
        </div>
      </div>
      <div className="panel hotline-filters">
        <div className="hotline-fields">
          <input id="hotlines-search" type="search" aria-label="Search resources" placeholder="Search"
            value={search} onChange={(event) => setSearch(event.target.value)} />
          <select id="hotlines-region" aria-label="Province or territory" value={region} onChange={(event) => { setRegion(event.target.value); setCity(""); }}>
            <option value="">All provinces and territories</option>
            {Object.entries(regions).map(([code, name]) => <option key={code} value={code}>{name}</option>)}
          </select>
          <select id="hotlines-city" aria-label="City" value={city} onChange={(event) => setCity(event.target.value)}>
            <option value="">All cities</option>
            {cities.map((name) => <option key={name}>{name}</option>)}
          </select>
        </div>
        <div className="hotline-switches">
          {homeRegion && (
            <div className="segmented" role="group" aria-label="Area">
              <button type="button" aria-pressed={region === homeRegion} onClick={() => { setRegion(homeRegion); setCity(""); }}>
                <MapPin size={17} aria-hidden="true" /> {regions[homeRegion]}
              </button>
              <button type="button" aria-pressed={!region} onClick={() => { setRegion(""); setCity(""); }}>
                <Globe size={17} aria-hidden="true" /> All Canada
              </button>
            </div>
          )}
          <div className="segmented" role="group" aria-label="Resource type">
            {["", "Hotlines", "Shelters"].map((value) => (
              <button key={value} type="button" aria-pressed={group === value} onClick={() => setGroup(value)}>
                {value || "All"}
              </button>
            ))}
          </div>
        </div>
        <div className="hotline-status">
          <small role="status">
            Showing {visible.length} of {resources.length} verified resources
          </small>
          {hasFilters && (
            <Button variant="quiet" onClick={clearFilters}>
              <RotateCcw size={15} aria-hidden="true" /> Clear filters
            </Button>
          )}
        </div>
      </div>
      {visible.length ? (
        <div className="hotline-grid">
          {visible.map((resource) => (
            <article className="panel hotline-tile" key={JSON.stringify([resource.region, resource.city, resource.group, resource.name])}>
              <div className="hotline-tile-head">
                <div className="hotline-tile-title">
                  <span className="hotline-kind-icon" aria-hidden="true">
                    {resource.group === "Hotlines" ? <PhoneCall size={18} /> : <House size={18} />}
                  </span>
                  <h3 className="hotline-name">{resource.name}</h3>
                </div>
                <span className="tag">{resource.group === "Hotlines" ? "Hotline" : "Shelter"}</span>
              </div>
              <p className="hotline-place"><MapPin size={15} aria-hidden="true" /> {resource.city}, {regions[resource.region]}</p>
              <p className="hotline-about">{resource.description}</p>
              {resource.hours && (
                <p className={isAlwaysOpen(resource.hours) ? "hotline-time is-24-7" : "hotline-time"}>
                  <Clock size={15} aria-hidden="true" /> Hours: {resource.hours}
                </p>
              )}
              <div className="hotline-ways">
                <a className="button hotline-call" href={`tel:${resource.phone.replace(/[^+\d]/g, "")}`} aria-label={`Call ${resource.name}, ${resource.phone}`}>
                  <Phone size={17} aria-hidden="true" /> Call {resource.phone}
                </a>
                <a className="button quiet" href={resource.website} target="_blank" rel="noopener noreferrer" aria-label={`Visit website for ${resource.name}`}>
                  <ExternalLink size={17} aria-hidden="true" /> Website
                </a>
              </div>
            </article>
          ))}
        </div>
      ) : (
        <Empty
          title="No matching resources"
          action={hasFilters ? <Button variant="outline" onClick={clearFilters}>Clear filters</Button> : undefined}
        >
          Try another search.
        </Empty>
      )}
    </section>
  );
}
